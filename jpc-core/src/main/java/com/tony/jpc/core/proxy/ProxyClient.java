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
import java.util.concurrent.TimeUnit;

/**
 * 代理客户端 - 支持 SOCKS5、SOCKS4、HTTP/HTTPS 代理
 */
public class ProxyClient {
    
    private static final Logger logger = LoggerFactory.getLogger(ProxyClient.class);
    
    private final ProxyServerConfig proxyServer;
    private final EventLoopGroup eventLoopGroup;
    
    public ProxyClient(ProxyServerConfig proxyServer) {
        this.proxyServer = proxyServer;
        this.eventLoopGroup = new NioEventLoopGroup(1);
    }
    
    /**
     * 通过代理服务器建立连接到目标地址
     * 
     * @param targetHost 目标主机
     * @param targetPort 目标端口
     * @return 建立的 Channel
     */
    public CompletableFuture<Channel> connect(String targetHost, int targetPort) {
        CompletableFuture<Channel> future = new CompletableFuture<>();
        
        String protocol = proxyServer.getProtocol().toUpperCase();
        
        switch (protocol) {
            case JpcConstants.PROXY_SOCKS5:
                connectViaSocks5(targetHost, targetPort, future);
                break;
            case JpcConstants.PROXY_SOCKS4:
                connectViaSocks4(targetHost, targetPort, future);
                break;
            case JpcConstants.PROXY_HTTP:
            case JpcConstants.PROXY_HTTPS:
                connectViaHttp(targetHost, targetPort, future);
                break;
            default:
                future.completeExceptionally(new IllegalArgumentException("不支持的代理协议: " + protocol));
        }
        
        return future;
    }
    
    /**
     * 通过 SOCKS5 代理连接
     */
    private void connectViaSocks5(String targetHost, int targetPort, CompletableFuture<Channel> future) {
        Bootstrap bootstrap = new Bootstrap();
        bootstrap.group(eventLoopGroup)
            .channel(NioSocketChannel.class)
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, proxyServer.getConnectTimeout())
            .handler(new ChannelInitializer<SocketChannel>() {
                @Override
                protected void initChannel(SocketChannel ch) {
                    ch.pipeline().addLast(new Socks5ProxyHandler(proxyServer, targetHost, targetPort, future));
                }
            });
        
        bootstrap.connect(proxyServer.getHost(), proxyServer.getPort())
            .addListener((ChannelFutureListener) f -> {
                if (!f.isSuccess()) {
                    future.completeExceptionally(f.cause());
                }
            });
    }
    
    /**
     * 通过 SOCKS4 代理连接
     */
    private void connectViaSocks4(String targetHost, int targetPort, CompletableFuture<Channel> future) {
        Bootstrap bootstrap = new Bootstrap();
        bootstrap.group(eventLoopGroup)
            .channel(NioSocketChannel.class)
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, proxyServer.getConnectTimeout())
            .handler(new ChannelInitializer<SocketChannel>() {
                @Override
                protected void initChannel(SocketChannel ch) {
                    ch.pipeline().addLast(new Socks4ProxyHandler(proxyServer, targetHost, targetPort, future));
                }
            });
        
        bootstrap.connect(proxyServer.getHost(), proxyServer.getPort())
            .addListener((ChannelFutureListener) f -> {
                if (!f.isSuccess()) {
                    future.completeExceptionally(f.cause());
                }
            });
    }
    
    /**
     * 通过 HTTP/HTTPS 代理连接（使用 CONNECT 方法）
     */
    private void connectViaHttp(String targetHost, int targetPort, CompletableFuture<Channel> future) {
        Bootstrap bootstrap = new Bootstrap();
        bootstrap.group(eventLoopGroup)
            .channel(NioSocketChannel.class)
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, proxyServer.getConnectTimeout())
            .handler(new ChannelInitializer<SocketChannel>() {
                @Override
                protected void initChannel(SocketChannel ch) {
                    ch.pipeline().addLast(new HttpProxyHandler(proxyServer, targetHost, targetPort, future));
                }
            });
        
        bootstrap.connect(proxyServer.getHost(), proxyServer.getPort())
            .addListener((ChannelFutureListener) f -> {
                if (!f.isSuccess()) {
                    future.completeExceptionally(f.cause());
                }
            });
    }
    
    /**
     * 关闭客户端
     */
    public void shutdown() {
        if (eventLoopGroup != null) {
            eventLoopGroup.shutdownGracefully(0, 5, TimeUnit.SECONDS);
        }
    }
}
