package com.tony.jpc.core.proxy;

import com.tony.jpc.common.constant.JpcConstants;
import com.tony.jpc.common.model.ProxyServerConfig;
import com.tony.jpc.core.p2p.JrpP2PClient;
import com.tony.jpc.core.p2p.P2PConnection;
import io.netty.bootstrap.Bootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.channel.*;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.codec.http.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 代理客户端 - 支持 SOCKS5、SOCKS4、HTTP/HTTPS 代理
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
     * 获取或创建到代理服务器的连接
     * 
     * @return 到代理服务器的 Channel
     */
    public CompletableFuture<Channel> getProxyConnection() {
        String poolKey = proxyServer.getHost() + ":" + proxyServer.getPort();
        
        // 尝试从连接池获取
        Channel existingChannel = proxyConnectionPool.get(poolKey);
        if (existingChannel != null && existingChannel.isActive()) {
            logger.debug("复用代理连接: {}", poolKey);
            return CompletableFuture.completedFuture(existingChannel);
        }
        
        // 连接池中没有可用连接，创建新连接
        if (connectionCount.get() >= MAX_CONNECTIONS) {
            logger.warn("代理连接数已达上限: {}", MAX_CONNECTIONS);
            CompletableFuture<Channel> failedFuture = new CompletableFuture<>();
            failedFuture.completeExceptionally(new RuntimeException("代理连接数已达上限"));
            return failedFuture;
        }
        
        return createProxyConnection(poolKey);
    }
    
    /**
     * 创建到代理服务器的新连接
     */
    private CompletableFuture<Channel> createProxyConnection(String poolKey) {
        CompletableFuture<Channel> future = new CompletableFuture<>();
        
        String protocol = proxyServer.getProtocol().toUpperCase();
        
        Bootstrap bootstrap = new Bootstrap();
        bootstrap.group(eventLoopGroup)
            .channel(NioSocketChannel.class)
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, proxyServer.getConnectTimeout())
            .option(ChannelOption.SO_KEEPALIVE, true)  // 启用 TCP KeepAlive
            .handler(new ChannelInitializer<SocketChannel>() {
                @Override
                protected void initChannel(SocketChannel ch) {
                    // 这里只建立到代理服务器的连接，不指定目标地址
                    // 目标地址在后续的数据转发时指定
                    ch.pipeline().addLast(new ProxyConnectionInitializer(proxyServer, future));
                }
            });
        
        bootstrap.connect(proxyServer.getHost(), proxyServer.getPort())
            .addListener((ChannelFutureListener) f -> {
                if (!f.isSuccess()) {
                    connectionCount.decrementAndGet();
                    future.completeExceptionally(f.cause());
                    logger.error("创建代理连接失败: {}", poolKey, f.cause());
                } else {
                    Channel channel = f.channel();
                    proxyConnectionPool.put(poolKey, channel);
                    connectionCount.incrementAndGet();
                    logger.info("创建代理连接成功: {}, 当前连接数: {}", poolKey, connectionCount.get());
                    
                    // 添加连接关闭监听器，自动从连接池移除
                    channel.closeFuture().addListener(closeFuture -> {
                        proxyConnectionPool.remove(poolKey);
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
     * 此方法分为两步：
     * 1. 获取到代理服务器的连接（从连接池或新建）
     * 2. 通过代理协议（SOCKS5/SOCKS4/HTTP CONNECT）建立到目标地址的隧道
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
        
        // 第一步：获取到代理服务器的连接
        return getProxyConnection().thenCompose(proxyChannel -> {
            // 第二步：通过代理协议建立到目标的连接
            return establishTargetConnection(proxyChannel, targetHost, targetPort);
        });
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
     * 通过代理协议建立到目标地址的连接
     */
    private CompletableFuture<Channel> establishTargetConnection(Channel proxyChannel, 
                                                                   String targetHost, 
                                                                   int targetPort) {
        CompletableFuture<Channel> future = new CompletableFuture<>();
        
        String protocol = proxyServer.getProtocol().toUpperCase();
        
        switch (protocol) {
            case JpcConstants.PROXY_SOCKS5:
                performSocks5Handshake(proxyChannel, targetHost, targetPort, future);
                break;
            case JpcConstants.PROXY_SOCKS4:
                performSocks4Handshake(proxyChannel, targetHost, targetPort, future);
                break;
            case JpcConstants.PROXY_HTTP:
            case JpcConstants.PROXY_HTTPS:
                performHttpConnect(proxyChannel, targetHost, targetPort, future);
                break;
            default:
                future.completeExceptionally(new IllegalArgumentException("不支持的代理协议: " + protocol));
        }
        
        return future;
    }
    
    /**
     * 执行 SOCKS5 握手
     */
    private void performSocks5Handshake(Channel proxyChannel, String targetHost, int targetPort, 
                                         CompletableFuture<Channel> future) {
        // 添加 SOCKS5 握手处理器
        Socks5HandshakeHandler handler = new Socks5HandshakeHandler(proxyServer, targetHost, targetPort, future);
        proxyChannel.pipeline().addLast(handler);
        
        // 立即触发握手（因为连接可能已经激活）
        if (proxyChannel.isActive()) {
            handler.startHandshake(proxyChannel);
        }
    }
    
    /**
     * 执行 SOCKS4 握手
     */
    private void performSocks4Handshake(Channel proxyChannel, String targetHost, int targetPort,
                                         CompletableFuture<Channel> future) {
        // 添加 SOCKS4 握手处理器
        Socks4HandshakeHandler handler = new Socks4HandshakeHandler(proxyServer, targetHost, targetPort, future);
        proxyChannel.pipeline().addLast(handler);
        
        // 立即触发握手（因为连接可能已经激活）
        if (proxyChannel.isActive()) {
            handler.startHandshake(proxyChannel);
        }
    }
    
    /**
     * 执行 HTTP CONNECT
     */
    private void performHttpConnect(Channel proxyChannel, String targetHost, int targetPort,
                                     CompletableFuture<Channel> future) {
        // 添加 HTTP CONNECT 处理器
        HttpConnectHandler handler = new HttpConnectHandler(proxyServer, targetHost, targetPort, future);
        proxyChannel.pipeline().addLast(handler);
        
        // 立即触发握手（因为连接可能已经激活）
        if (proxyChannel.isActive()) {
            handler.startHandshake(proxyChannel);
        }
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
