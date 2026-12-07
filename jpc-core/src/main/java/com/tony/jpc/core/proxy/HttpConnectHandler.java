package com.tony.jpc.core.proxy;

import com.tony.jpc.common.model.ProxyServerConfig;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.handler.codec.http.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.CompletableFuture;

/**
 * HTTP CONNECT 处理器
 * <p>
 * 在已有的代理连接上执行 HTTP CONNECT 方法，建立到目标地址的隧道
 */
public class HttpConnectHandler extends ChannelInboundHandlerAdapter {
    
    private static final Logger logger = LoggerFactory.getLogger(HttpConnectHandler.class);
    
    private final ProxyServerConfig proxyServer;
    private final String targetHost;
    private final int targetPort;
    private final CompletableFuture<Channel> future;
    
    public HttpConnectHandler(ProxyServerConfig proxyServer, String targetHost, int targetPort,
                               CompletableFuture<Channel> future) {
        this.proxyServer = proxyServer;
        this.targetHost = targetHost;
        this.targetPort = targetPort;
        this.future = future;
    }
    
    @Override
    public void channelActive(ChannelHandlerContext ctx) throws Exception {
        // 连接激活后，发送 HTTP CONNECT 请求
        sendConnectRequest(ctx);
    }
    
    /**
     * 手动启动握手（用于连接已激活的情况）
     */
    public void startHandshake(Channel channel) {
        if (channel.isActive()) {
            sendConnectRequest(channel.pipeline().context(this));
        }
    }
    
    /**
     * 发送 HTTP CONNECT 请求
     */
    private void sendConnectRequest(ChannelHandlerContext ctx) {
        String connectAddress = targetHost + ":" + targetPort;
        
        DefaultFullHttpRequest request = new DefaultFullHttpRequest(
                HttpVersion.HTTP_1_1,
                HttpMethod.CONNECT,
                connectAddress
        );
        
        // 添加 Host 头
        request.headers().set(HttpHeaderNames.HOST, connectAddress);
        
        // 如果有认证信息，添加 Proxy-Authorization 头
        if (proxyServer.getUsername() != null && !proxyServer.getUsername().isEmpty()) {
            String auth = proxyServer.getUsername() + ":" + 
                         (proxyServer.getPassword() != null ? proxyServer.getPassword() : "");
            String encodedAuth = Base64.getEncoder().encodeToString(auth.getBytes(StandardCharsets.UTF_8));
            request.headers().set(HttpHeaderNames.PROXY_AUTHORIZATION, "Basic " + encodedAuth);
        }
        
        // 添加 User-Agent
        request.headers().set(HttpHeaderNames.USER_AGENT, "JPC-Proxy/1.0");
        
        ctx.writeAndFlush(request);
        logger.debug("HTTP CONNECT: 发送请求 -> {}", connectAddress);
    }
    
    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (msg instanceof HttpResponse) {
            HttpResponse response = (HttpResponse) msg;
            HttpResponseStatus status = response.status();
            
            logger.debug("HTTP CONNECT: 收到响应 - {}", status);
            
            if (status.code() == 200) {
                // CONNECT 成功
                logger.debug("HTTP CONNECT 代理连接建立成功: {}:{} -> {}:{}",
                        proxyServer.getHost(), proxyServer.getPort(), targetHost, targetPort);
                
                // 移除 HTTP 解码器和握手处理器，连接已准备好传输原始数据
                ctx.pipeline().remove("codec"); // 移除 HTTP codec（如果存在）
                ctx.pipeline().remove(this);
                
                // 完成 future
                future.complete(ctx.channel());
            } else {
                // CONNECT 失败
                String errorMsg = "HTTP CONNECT 失败: " + status;
                logger.error("{}", errorMsg);
                future.completeExceptionally(new RuntimeException(errorMsg));
                ctx.close();
            }
        }
    }
    
    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        logger.error("HTTP CONNECT 异常", cause);
        future.completeExceptionally(cause);
        ctx.close();
    }
}
