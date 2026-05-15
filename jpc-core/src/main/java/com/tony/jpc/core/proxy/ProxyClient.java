package com.tony.jpc.core.proxy;

import com.tony.jpc.common.constant.JpcConstants;
import com.tony.jpc.common.model.ProxyServerConfig;
import com.tony.jpc.core.p2p.JrpP2PClient;
import io.netty.bootstrap.Bootstrap;
import io.netty.channel.*;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 代理客户端 - 支持 SOCKS5、SOCKS4、HTTP/HTTPS 代理，支持和JRP配合实现P2P
 * <p>
 * 采用连接池模式，提前建立与代理服务器的连接，实现连接复用
 */
public class ProxyClient {

    private static final Logger logger = LoggerFactory.getLogger(ProxyClient.class);

    private final ProxyServerConfig proxyServer;
    private final EventLoopGroup eventLoopGroup;

    /**
     * JRP P2P 客户端（仅当协议为 JRP_P2P 时使用）
     */
    private JrpP2PClient jrpP2PClient;

    /**
     * 代理服务器连接池 (key: "host:port", value: Channel)
     * 注意：这里存储的是到代理服务器的连接，不是到目标服务器的连接
     */
    private final ConcurrentHashMap<String, Channel> proxyConnectionPool = new ConcurrentHashMap<>();

    /**
     * 连接计数器，用于监控
     */
    private final AtomicInteger connectionCount = new AtomicInteger(0);

    /**
     * 最大连接数限制
     */
    private static final int MAX_CONNECTIONS = 100;

    public ProxyClient(ProxyServerConfig proxyServer) {
        this.proxyServer = proxyServer;
        this.eventLoopGroup = new NioEventLoopGroup(1);

        // 如果是 JRP P2P 协议，初始化 P2P 客户端
        if (JpcConstants.PROXY_JRP_P2P.equalsIgnoreCase(proxyServer.getProtocol())) {
            this.jrpP2PClient = new JrpP2PClient(proxyServer);
        }

        // 预创建一些代理连接（可选）
        preCreateProxyConnections();
    }

    /**
     * 预创建代理连接池
     */
    private void preCreateProxyConnections() {
        // 可以根据配置预创建一定数量的连接
        // 这里暂时不预创建，按需创建
        logger.info("代理客户端初始化完成: {}:{}", proxyServer.getHost(), proxyServer.getPort());
    }

    /**
     * 获取或创建到代理服务器的连接（已完成协议握手）
     *
     * @param targetHost 目标主机
     * @param targetPort 目标端口
     * @return 到代理服务器的 Channel（已完成握手）
     */
    public CompletableFuture<Channel> getProxyConnection(String targetHost, int targetPort) {
        // 对于 SOCKS5/SOCKS4/HTTP 等协议，每次都需要创建新连接并执行握手
        // 因为握手包含了目标地址信息
        return createProxyConnectionWithHandshake(targetHost, targetPort);
    }

    /**
     * 创建到代理服务器的新连接并执行协议握手
     */
    private CompletableFuture<Channel> createProxyConnectionWithHandshake(String targetHost, int targetPort) {
        if (connectionCount.get() >= MAX_CONNECTIONS) {
            logger.warn("代理连接数已达上限: {}", MAX_CONNECTIONS);
            CompletableFuture<Channel> failedFuture = new CompletableFuture<>();
            failedFuture.completeExceptionally(new RuntimeException("代理连接数已达上限"));
            return failedFuture;
        }

        CompletableFuture<Channel> future = new CompletableFuture<>();
        String protocol = proxyServer.getProtocol().toUpperCase();

        Bootstrap bootstrap = new Bootstrap();
        bootstrap.group(eventLoopGroup)
                .channel(NioSocketChannel.class)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, proxyServer.getConnectTimeout())
                .option(ChannelOption.SO_KEEPALIVE, true)
                .handler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel ch) {
                        // 连接建立后，立即执行协议握手
                        ch.pipeline().addLast(new ProxyHandshakeHandler(proxyServer, targetHost, targetPort, future));
                    }
                });

        String poolKey = proxyServer.getHost() + ":" + proxyServer.getPort();
        
        bootstrap.connect(proxyServer.getHost(), proxyServer.getPort())
                .addListener((ChannelFutureListener) f -> {
                    if (!f.isSuccess()) {
                        // 连接失败，future 已经在 ProxyHandshakeHandler 中完成异常
                        future.completeExceptionally(f.cause());
                        logger.error("创建代理连接失败: {}", poolKey, f.cause());
                    } else {
                        Channel channel = f.channel();
                        // 连接成功，增加计数
                        connectionCount.incrementAndGet();
                        logger.info("创建代理连接并准备握手: {}, 当前连接数: {}", poolKey, connectionCount.get());

                        // 添加连接关闭监听器（包括握手失败、正常关闭等所有情况）
                        channel.closeFuture().addListener(closeFuture -> {
                            connectionCount.decrementAndGet();
                            logger.debug("代理连接已关闭: {}, 剩余连接数: {}", poolKey, connectionCount.get());
                        });
                    }
                });

        return future;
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
        // 如果是 JRP P2P 协议，使用 P2P 连接
        if (JpcConstants.PROXY_JRP_P2P.equalsIgnoreCase(proxyServer.getProtocol())) {
            return connectViaP2P(targetHost, targetPort);
        }

        // 获取已完成代理握手的连接
        return getProxyConnection(targetHost, targetPort);
    }

    /**
     * 通过 JRP P2P 建立连接
     */
    private CompletableFuture<Channel> connectViaP2P(String targetHost, int targetPort) {
        CompletableFuture<Channel> future = new CompletableFuture<>();

        if (jrpP2PClient == null) {
            future.completeExceptionally(new IllegalStateException("JRP P2P 客户端未初始化"));
            return future;
        }

        // 连接到信令服务器并认证（如果还未连接）
        // 发起 P2P 打洞请求
        String peerId = targetHost; // 这里简化处理，实际应该根据配置确定对端ID

        jrpP2PClient.initiateP2PConnection(peerId, "TCP")
                .thenAccept(p2pConnection -> {
                    logger.info("P2P 连接建立成功: {}", peerId);
                    // TODO: 将 P2PConnection 包装成 Netty Channel
                    // 目前暂时返回一个失败的 Future
                    future.completeExceptionally(new UnsupportedOperationException("P2P Channel 包装尚未实现"));
                })
                .exceptionally(ex -> {
                    logger.error("P2P 连接失败，回退到中继模式", ex);
                    // TODO: 实现中继模式回退
                    future.completeExceptionally(new RuntimeException("P2P 连接失败，中继模式尚未实现", ex));
                    return null;
                });

        return future;
    }

    /**
     * 关闭客户端
     */
    public void shutdown() {
        // 关闭 JRP P2P 客户端
        if (jrpP2PClient != null) {
            jrpP2PClient.shutdown();
        }

        // 关闭所有代理连接
        proxyConnectionPool.values().forEach(channel -> {
            if (channel != null && channel.isActive()) {
                channel.close();
            }
        });
        proxyConnectionPool.clear();

        // 关闭 EventLoopGroup
        if (eventLoopGroup != null) {
            eventLoopGroup.shutdownGracefully(0, 5, TimeUnit.SECONDS);
        }

        logger.info("代理客户端已关闭，共关闭 {} 个连接", connectionCount.get());
    }

    /**
     * 获取当前连接数
     */
    public int getConnectionCount() {
        return connectionCount.get();
    }
}
