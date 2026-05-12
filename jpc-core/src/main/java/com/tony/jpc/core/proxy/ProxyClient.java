package com.tony.jpc.core.proxy;

import com.tony.jpc.common.constant.JpcConstants;
import com.tony.jpc.common.model.ProxyServerConfig;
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
        // 第一步：获取到代理服务器的连接
        return getProxyConnection().thenCompose(proxyChannel -> {
            // 第二步：通过代理协议建立到目标的连接
            return establishTargetConnection(proxyChannel, targetHost, targetPort);
        });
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
