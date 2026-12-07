package com.tony.jpc.core.proxy;

import com.tony.jpc.common.model.ProxyServerConfig;
import io.netty.bootstrap.Bootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 代理客户端 - 支持 SOCKS5、SOCKS4、HTTP/HTTPS 代理，支持和JRP配合实现P2P
 * <p>
 * 采用连接池模式：预建立到代理服务器的 TCP 连接放入空闲池，使用时从池中取出
 * 并执行目标协议握手，省去 TCP 建连往返，实现连接复用。
 * <p>
 * 注意：SOCKS5/SOCKS4/HTTP CONNECT 的握手均携带目标地址，握手完成后连接即绑定到
 * 单一目标，无法跨目标复用；因此这里的"复用"是指复用预建立、尚未握手的底层连接。
 */
public class ProxyClient {

    private static final Logger logger = LoggerFactory.getLogger(ProxyClient.class);

    /** 默认最大总连接数（空闲 + 在途 + 使用中） */
    private static final int DEFAULT_MAX_CONNECTIONS = 100;

    /** 默认空闲池目标大小 */
    private static final int DEFAULT_MIN_IDLE_CONNECTIONS = 5;

    private final ProxyServerConfig proxyServer;
    private final EventLoopGroup eventLoopGroup;

    /** 最大总连接数（空闲 + 在途 + 使用中） */
    private final int maxConnections;

    /** 空闲池目标大小 */
    private final int minIdleConnections;

    /**
     * 空闲连接池：已 TCP 连接到代理服务器、尚未执行协议握手的 Channel。
     */
    private final Queue<Channel> idlePool = new ConcurrentLinkedQueue<>();

    /**
     * 总连接数（含在途建立中的预留槽位）。
     * 采用"发起时 +1、失败或关闭时 -1"的预留语义，保证并发下不超上限。
     */
    private final AtomicInteger connectionCount = new AtomicInteger(0);

    /**
     * 在途预连接数（已预留槽位、尚未完成回调的空闲连接），用于补充池时避免重复创建。
     */
    private final AtomicInteger pendingPreConnects = new AtomicInteger(0);

    public ProxyClient(ProxyServerConfig proxyServer) {
        this.proxyServer = proxyServer;
        Integer max = proxyServer.getMaxConnections();
        Integer min = proxyServer.getMinIdleConnections();
        this.maxConnections = (max != null && max > 0) ? max : DEFAULT_MAX_CONNECTIONS;
        this.minIdleConnections = (min != null && min >= 0) ? min : DEFAULT_MIN_IDLE_CONNECTIONS;
        this.eventLoopGroup = new NioEventLoopGroup(1);

        preCreateProxyConnections();
    }

    /**
     * 预创建空闲连接池
     */
    private void preCreateProxyConnections() {
        ensureIdleConnections();
        logger.info("代理客户端初始化完成: {}:{}, 空闲池目标: {}",
                proxyServer.getHost(), proxyServer.getPort(), minIdleConnections);
    }

    /**
     * 补充空闲池到目标大小（不足时发起预连接补齐）。
     */
    private void ensureIdleConnections() {
        while (idlePool.size() + pendingPreConnects.get() < minIdleConnections) {
            if (!preConnect()) {
                break;
            }
        }
    }

    /**
     * 发起一次到代理服务器的 TCP 预连接（不执行协议握手），成功后放入空闲池。
     *
     * @return false 表示已达连接上限，未发起
     */
    private boolean preConnect() {
        // 预留一个槽位，超过上限则放弃
        if (connectionCount.incrementAndGet() > maxConnections) {
            connectionCount.decrementAndGet();
            return false;
        }
        pendingPreConnects.incrementAndGet();

        Bootstrap bootstrap = newBootstrap(new ChannelInitializer<SocketChannel>() {
            @Override
            protected void initChannel(SocketChannel ch) {
                // 空闲连接暂不挂处理器，等待握手时再挂载
            }
        });

        String poolKey = poolKey();
        bootstrap.connect(proxyServer.getHost(), proxyServer.getPort())
                .addListener((ChannelFutureListener) f -> {
                    pendingPreConnects.decrementAndGet();
                    if (f.isSuccess()) {
                        Channel channel = f.channel();
                        channel.closeFuture().addListener(closeFuture -> {
                            connectionCount.decrementAndGet();
                            idlePool.remove(channel);
                            logger.debug("预连接已关闭: {}, 剩余连接数: {}", poolKey, connectionCount.get());
                        });
                        idlePool.offer(channel);
                        logger.debug("预连接成功: {}, 空闲数: {}", poolKey, idlePool.size());
                    } else {
                        // 预连接失败，释放预留槽位
                        connectionCount.decrementAndGet();
                        logger.warn("预连接失败: {}, 原因: {}", poolKey, f.cause().getMessage());
                    }
                });
        return true;
    }

    /**
     * 获取或创建到代理服务器的连接（已完成协议握手）
     *
     * @param targetHost 目标主机
     * @param targetPort 目标端口
     * @return 到代理服务器的 Channel（已完成握手）
     */
    public CompletableFuture<Channel> getProxyConnection(String targetHost, int targetPort) {
        Channel idle = borrowIdleConnection();
        if (idle != null) {
            // 复用空闲连接：挂载握手处理器并在其事件循环上触发握手
            CompletableFuture<Channel> future = handshakeOnIdleChannel(idle, targetHost, targetPort);
            ensureIdleConnections();
            return future;
        }
        // 无空闲连接，直接新建并握手（优先保证本次请求），再补充空闲池
        CompletableFuture<Channel> future = createProxyConnectionWithHandshake(targetHost, targetPort);
        ensureIdleConnections();
        return future;
    }

    /**
     * 从空闲池取出一个可用连接；池中已失效的连接直接丢弃（计数由关闭监听器扣减）。
     */
    private Channel borrowIdleConnection() {
        Channel channel;
        while ((channel = idlePool.poll()) != null) {
            if (channel.isActive()) {
                return channel;
            }
        }
        return null;
    }

    /**
     * 在已预连接的 Channel 上执行协议握手。
     */
    private CompletableFuture<Channel> handshakeOnIdleChannel(Channel idle, String targetHost, int targetPort) {
        CompletableFuture<Channel> future = new CompletableFuture<>();
        ProxyHandshakeHandler handshakeHandler =
                new ProxyHandshakeHandler(proxyServer, targetHost, targetPort, future);
        // Channel 已激活（channelActive 已触发），必须手动在事件循环上挂载并启动握手
        idle.eventLoop().execute(() -> {
            if (!idle.isActive()) {
                future.completeExceptionally(new RuntimeException("空闲连接已失效"));
                return;
            }
            idle.pipeline().addLast(handshakeHandler);
            handshakeHandler.startHandshake(idle);
        });
        return future;
    }

    /**
     * 创建到代理服务器的新连接并执行协议握手
     */
    private CompletableFuture<Channel> createProxyConnectionWithHandshake(String targetHost, int targetPort) {
        // 预留一个槽位，超过上限则失败
        if (connectionCount.incrementAndGet() > maxConnections) {
            connectionCount.decrementAndGet();
            logger.warn("代理连接数已达上限: {}", maxConnections);
            CompletableFuture<Channel> failedFuture = new CompletableFuture<>();
            failedFuture.completeExceptionally(new RuntimeException("代理连接数已达上限"));
            return failedFuture;
        }

        CompletableFuture<Channel> future = new CompletableFuture<>();
        String poolKey = poolKey();

        Bootstrap bootstrap = newBootstrap(new ChannelInitializer<SocketChannel>() {
            @Override
            protected void initChannel(SocketChannel ch) {
                ch.pipeline().addLast(new ProxyHandshakeHandler(proxyServer, targetHost, targetPort, future));
            }
        });

        bootstrap.connect(proxyServer.getHost(), proxyServer.getPort())
                .addListener((ChannelFutureListener) f -> {
                    if (!f.isSuccess()) {
                        // 连接失败，释放预留槽位
                        connectionCount.decrementAndGet();
                        future.completeExceptionally(f.cause());
                        logger.error("创建代理连接失败: {}", poolKey, f.cause());
                    } else {
                        Channel channel = f.channel();
                        logger.debug("创建代理连接并准备握手: {}, 当前连接数: {}", poolKey, connectionCount.get());

                        // 连接关闭（含握手失败、正常关闭）时释放槽位
                        channel.closeFuture().addListener(closeFuture -> {
                            connectionCount.decrementAndGet();
                            logger.debug("代理连接已关闭: {}, 剩余连接数: {}", poolKey, connectionCount.get());
                        });
                    }
                });

        return future;
    }

    private Bootstrap newBootstrap(ChannelInitializer<SocketChannel> handler) {
        Bootstrap bootstrap = new Bootstrap();
        bootstrap.group(eventLoopGroup)
                .channel(NioSocketChannel.class)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, proxyServer.getConnectTimeout())
                .option(ChannelOption.SO_KEEPALIVE, true)
                .handler(handler);
        return bootstrap;
    }

    private String poolKey() {
        return proxyServer.getHost() + ":" + proxyServer.getPort();
    }

    /**
     * 通过代理服务器建立连接到目标地址
     * <p>
     * 此方法直接获取已完成代理握手的连接，可以直接传输数据
     *
     * @param targetHost 目标主机
     * @param targetPort 目标端口
     * @return 建立的 Channel（已完成代理握手，可以直接传输数据）
     */
    public CompletableFuture<Channel> connect(String targetHost, int targetPort) {
        return getProxyConnection(targetHost, targetPort);
    }

    /**
     * 关闭客户端
     */
    public void shutdown() {
        // 关闭所有空闲连接
        idlePool.forEach(channel -> {
            if (channel != null && channel.isActive()) {
                channel.close();
            }
        });
        idlePool.clear();

        // 关闭 EventLoopGroup
        if (eventLoopGroup != null) {
            eventLoopGroup.shutdownGracefully(0, 5, TimeUnit.SECONDS);
        }

        logger.info("代理客户端已关闭，剩余连接数: {}", connectionCount.get());
    }

    /**
     * 获取当前连接数（含空闲、在途、使用中）
     */
    public int getConnectionCount() {
        return connectionCount.get();
    }
}
