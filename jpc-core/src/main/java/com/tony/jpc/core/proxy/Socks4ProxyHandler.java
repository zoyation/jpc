package com.tony.jpc.core.proxy;

import com.tony.jpc.common.model.ProxyServerConfig;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.util.concurrent.CompletableFuture;

/**
 * SOCKS4 代理处理器
 */
public class Socks4ProxyHandler extends SimpleChannelInboundHandler<ByteBuf> {
    
    private static final Logger logger = LoggerFactory.getLogger(Socks4ProxyHandler.class);
    
    private final ProxyServerConfig proxyServer;
    private final String targetHost;
    private final int targetPort;
    private final CompletableFuture<Channel> connectionFuture;
    
    public Socks4ProxyHandler(ProxyServerConfig proxyServer, String targetHost, int targetPort,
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
        try {
            boolean isSocks4a = proxyServer.getSocks4a() != null && proxyServer.getSocks4a();
            String userId = (proxyServer.getAuthEnabled() != null && proxyServer.getAuthEnabled() && 
                           proxyServer.getUserId() != null && !proxyServer.getUserId().isEmpty()) 
                           ? proxyServer.getUserId() : "";
            
            if (isSocks4a) {
                // SOCKS4A: 使用域名而不是IP地址
                sendSocks4aRequest(ctx, userId);
            } else {
                // SOCKS4: 使用IP地址
                sendSocks4Request(ctx, userId);
            }
        } catch (Exception e) {
            connectionFuture.completeExceptionally(e);
        }
    }
    
    /**
     * 发送SOCKS4请求（使用IP地址）
     */
    private void sendSocks4Request(ChannelHandlerContext ctx, String userId) throws Exception {
        ByteBuf buf = ctx.alloc().buffer(9 + userId.length() + 1);
        buf.writeByte(0x04); // SOCKS4 版本
        buf.writeByte(0x01); // CONNECT 命令
        buf.writeShort(targetPort);
        
        InetAddress address = InetAddress.getByName(targetHost);
        buf.writeBytes(address.getAddress());
        
        // UserID
        if (userId != null && !userId.isEmpty()) {
            buf.writeBytes(userId.getBytes("UTF-8"));
        }
        buf.writeByte(0x00); // NULL 终止符
        
        ctx.writeAndFlush(buf);
        logger.debug("SOCKS4: 发送连接请求 {}:{}, userId:{}", targetHost, targetPort, userId);
    }
    
    /**
     * 发送SOCKS4A请求（使用域名）
     */
    private void sendSocks4aRequest(ChannelHandlerContext ctx, String userId) throws Exception {
        ByteBuf buf = ctx.alloc().buffer(9 + userId.length() + 1 + targetHost.length() + 1);
        buf.writeByte(0x04); // SOCKS4 版本
        buf.writeByte(0x01); // CONNECT 命令
        buf.writeShort(targetPort);
        
        // SOCKS4A 使用特殊的 IP 地址 0.0.0.x (x != 0)
        buf.writeByte(0x00);
        buf.writeByte(0x00);
        buf.writeByte(0x00);
        buf.writeByte(0x01);
        
        // UserID
        if (userId != null && !userId.isEmpty()) {
            buf.writeBytes(userId.getBytes("UTF-8"));
        }
        buf.writeByte(0x00); // NULL 终止符
        
        // 域名
        buf.writeBytes(targetHost.getBytes("UTF-8"));
        buf.writeByte(0x00); // NULL 终止符
        
        ctx.writeAndFlush(buf);
        logger.debug("SOCKS4A: 发送连接请求 {}:{}, userId:{}", targetHost, targetPort, userId);
    }
    
    @Override
    protected void channelRead0(ChannelHandlerContext ctx, ByteBuf msg) throws Exception {
        if (msg.readableBytes() < 8) {
            return;
        }
        
        byte vn = msg.readByte();
        byte cd = msg.readByte();
        
        if (vn != 0x00) {
            connectionFuture.completeExceptionally(new RuntimeException("SOCKS4 响应版本错误"));
            return;
        }
        
        if (cd != 0x5A) {
            connectionFuture.completeExceptionally(new RuntimeException("SOCKS4 连接失败，错误码: " + cd));
            return;
        }
        
        logger.info("SOCKS4 代理连接成功: {}:{} -> {}:{}", 
            proxyServer.getHost(), proxyServer.getPort(), targetHost, targetPort);
        
        ctx.pipeline().remove(this);
        connectionFuture.complete(ctx.channel());
    }
    
    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        logger.error("SOCKS4 代理异常", cause);
        connectionFuture.completeExceptionally(cause);
        ctx.close();
    }
}
