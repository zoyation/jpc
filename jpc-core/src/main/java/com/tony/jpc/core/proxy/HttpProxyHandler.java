package com.tony.jpc.core.proxy;

import com.tony.jpc.common.model.ProxyServerConfig;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.http.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.CompletableFuture;

/**
 * HTTP/HTTPS 代理处理器（使用 CONNECT 方法）
 */
public class HttpProxyHandler extends SimpleChannelInboundHandler<FullHttpResponse> {
    
    private static final Logger logger = LoggerFactory.getLogger(HttpProxyHandler.class);
    
    private final ProxyServerConfig proxyServer;
    private final String targetHost;
    private final int targetPort;
    private final CompletableFuture<Channel> connectionFuture;
    
    public HttpProxyHandler(ProxyServerConfig proxyServer, String targetHost, int targetPort,
                            CompletableFuture<Channel> connectionFuture) {
        this.proxyServer = proxyServer;
        this.targetHost = targetHost;
        this.targetPort = targetPort;
        this.connectionFuture = connectionFuture;
    }
    
    @Override
    public void channelActive(ChannelHandlerContext ctx) throws Exception {
        sendConnectRequest(ctx);
    }
    
    private void sendConnectRequest(ChannelHandlerContext ctx) {
        // 构建 CONNECT 请求
        String connectAddress = targetHost + ":" + targetPort;
        DefaultFullHttpRequest request = new DefaultFullHttpRequest(
            HttpVersion.HTTP_1_1,
            HttpMethod.CONNECT,
            connectAddress
        );
        
        // 添加 Host 头
        request.headers().set(HttpHeaderNames.HOST, connectAddress);
        
        // 如果需要认证，添加 Proxy-Authorization 头
        if (proxyServer.getAuthEnabled() != null && proxyServer.getAuthEnabled() &&
            proxyServer.getUsername() != null && !proxyServer.getUsername().isEmpty()) {
            String auth = proxyServer.getUsername() + ":" + 
                (proxyServer.getPassword() != null ? proxyServer.getPassword() : "");
            String encodedAuth = Base64.getEncoder().encodeToString(auth.getBytes(StandardCharsets.UTF_8));
            request.headers().set(HttpHeaderNames.PROXY_AUTHORIZATION, "Basic " + encodedAuth);
            logger.debug("HTTP: 使用认证，用户名:{}", proxyServer.getUsername());
        } else {
            logger.debug("HTTP: 未启用认证或认证信息不完整");
        }
        
        request.headers().set(HttpHeaderNames.PROXY_CONNECTION, "keep-alive");
        
        ctx.writeAndFlush(request);
        logger.debug("HTTP: 发送 CONNECT 请求 {}", connectAddress);
    }
    
    @Override
    protected void channelRead0(ChannelHandlerContext ctx, FullHttpResponse msg) throws Exception {
        HttpResponseStatus status = msg.status();
        
        if (status.code() == 200) {
            logger.info("HTTP 代理连接成功: {}:{} -> {}:{}", 
                proxyServer.getHost(), proxyServer.getPort(), targetHost, targetPort);
            
            // 移除 HTTP 编解码器和当前 handler
            ctx.pipeline().remove("codec");
            ctx.pipeline().remove(this);
            
            // 完成连接
            connectionFuture.complete(ctx.channel());
        } else {
            connectionFuture.completeExceptionally(
                new RuntimeException("HTTP 代理连接失败: " + status)
            );
        }
    }
    
    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        logger.error("HTTP 代理异常", cause);
        connectionFuture.completeExceptionally(cause);
        ctx.close();
    }
}
