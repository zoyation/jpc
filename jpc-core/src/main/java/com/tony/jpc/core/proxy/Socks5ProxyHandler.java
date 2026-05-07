package com.tony.jpc.core.proxy;

import com.tony.jpc.common.model.ProxyServerConfig;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

/**
 * SOCKS5 代理处理器
 */
public class Socks5ProxyHandler extends SimpleChannelInboundHandler<ByteBuf> {
    
    private static final Logger logger = LoggerFactory.getLogger(Socks5ProxyHandler.class);
    
    private final ProxyServerConfig proxyServer;
    private final String targetHost;
    private final int targetPort;
    private final CompletableFuture<Channel> connectionFuture;
    
    private int step = 0; // 0: 发送认证方法, 1: 接收认证响应, 2: 发送连接请求, 3: 接收连接响应
    
    public Socks5ProxyHandler(ProxyServerConfig proxyServer, String targetHost, int targetPort, 
                              CompletableFuture<Channel> connectionFuture) {
        this.proxyServer = proxyServer;
        this.targetHost = targetHost;
        this.targetPort = targetPort;
        this.connectionFuture = connectionFuture;
    }
    
    @Override
    public void channelActive(ChannelHandlerContext ctx) throws Exception {
        // 步骤 1: 发送认证方法选择
        sendAuthMethodSelection(ctx);
    }
    
    /**
     * 发送认证方法选择
     */
    private void sendAuthMethodSelection(ChannelHandlerContext ctx) {
        ByteBuf buf = ctx.alloc().buffer(3);
        buf.writeByte(0x05); // SOCKS5 版本
        
        if (proxyServer.getAuthEnabled() != null && proxyServer.getAuthEnabled() &&
            proxyServer.getUsername() != null && !proxyServer.getUsername().isEmpty()) {
            // 需要用户名密码认证
            buf.writeByte(2); // 支持的认证方法数量
            buf.writeByte(0x00); // 无需认证
            buf.writeByte(0x02); // 用户名/密码认证
            logger.debug("SOCKS5: 启用认证，用户名:{}", proxyServer.getUsername());
        } else {
            // 无需认证
            buf.writeByte(1); // 支持的认证方法数量
            buf.writeByte(0x00); // 无需认证
            logger.debug("SOCKS5: 未启用认证或认证信息不完整");
        }
        
        ctx.writeAndFlush(buf);
        step = 1;
        logger.debug("SOCKS5: 发送认证方法选择");
    }
    
    @Override
    protected void channelRead0(ChannelHandlerContext ctx, ByteBuf msg) throws Exception {
        switch (step) {
            case 1:
                handleAuthResponse(ctx, msg);
                break;
            case 2:
                handleConnectResponse(ctx, msg);
                break;
            default:
                logger.warn("SOCKS5: 未知步骤 {}", step);
        }
    }
    
    /**
     * 处理认证响应
     */
    private void handleAuthResponse(ChannelHandlerContext ctx, ByteBuf msg) {
        if (msg.readableBytes() < 2) {
            connectionFuture.completeExceptionally(new RuntimeException("SOCKS5 认证响应数据不足"));
            return;
        }
        
        byte version = msg.readByte();
        byte method = msg.readByte();
        
        if (version != 0x05) {
            connectionFuture.completeExceptionally(new RuntimeException("SOCKS5 版本不匹配: " + version));
            return;
        }
        
        if (method == 0x00) {
            // 无需认证，直接发送连接请求
            logger.debug("SOCKS5: 无需认证");
            sendConnectRequest(ctx);
        } else if (method == 0x02) {
            // 需要用户名密码认证
            logger.debug("SOCKS5: 进行用户名密码认证");
            sendUsernamePasswordAuth(ctx);
        } else {
            connectionFuture.completeExceptionally(new RuntimeException("SOCKS5 不支持的认证方法: " + method));
        }
    }
    
    /**
     * 发送用户名密码认证
     */
    private void sendUsernamePasswordAuth(ChannelHandlerContext ctx) {
        String username = proxyServer.getUsername();
        String password = proxyServer.getPassword();
        
        byte[] userBytes = username.getBytes(StandardCharsets.UTF_8);
        byte[] passBytes = password != null ? password.getBytes(StandardCharsets.UTF_8) : new byte[0];
        
        ByteBuf buf = ctx.alloc().buffer(3 + userBytes.length + passBytes.length);
        buf.writeByte(0x01); // 认证版本
        buf.writeByte((byte) userBytes.length);
        buf.writeBytes(userBytes);
        buf.writeByte((byte) passBytes.length);
        buf.writeBytes(passBytes);
        
        ctx.writeAndFlush(buf);
        step = 2; // 下一步等待认证结果
        logger.debug("SOCKS5: 发送用户名密码认证");
    }
    
    /**
     * 发送连接请求
     */
    private void sendConnectRequest(ChannelHandlerContext ctx) {
        ByteBuf buf = ctx.alloc().buffer();
        buf.writeByte(0x05); // SOCKS5 版本
        buf.writeByte(0x01); // CONNECT 命令
        buf.writeByte(0x00); // RSV
        
        // 判断目标是域名还是 IP
        try {
            InetAddress address = InetAddress.getByName(targetHost);
            if (address instanceof java.net.Inet4Address) {
                // IPv4
                buf.writeByte(0x01); // ATYP: IPv4
                buf.writeBytes(address.getAddress());
            } else {
                // IPv6
                buf.writeByte(0x04); // ATYP: IPv6
                buf.writeBytes(address.getAddress());
            }
        } catch (Exception e) {
            // 域名
            buf.writeByte(0x03); // ATYP: DOMAINNAME
            byte[] hostBytes = targetHost.getBytes(StandardCharsets.UTF_8);
            buf.writeByte((byte) hostBytes.length);
            buf.writeBytes(hostBytes);
        }
        
        buf.writeShort(targetPort);
        
        ctx.writeAndFlush(buf);
        step = 3;
        logger.debug("SOCKS5: 发送连接请求 {}:{} ", targetHost, targetPort);
    }
    
    /**
     * 处理连接响应
     */
    private void handleConnectResponse(ChannelHandlerContext ctx, ByteBuf msg) {
        if (msg.readableBytes() < 4) {
            connectionFuture.completeExceptionally(new RuntimeException("SOCKS5 连接响应数据不足"));
            return;
        }
        
        byte version = msg.readByte();
        byte reply = msg.readByte();
        msg.readByte(); // RSV
        byte atyp = msg.readByte();
        
        if (version != 0x05) {
            connectionFuture.completeExceptionally(new RuntimeException("SOCKS5 版本不匹配"));
            return;
        }
        
        if (reply != 0x00) {
            connectionFuture.completeExceptionally(new RuntimeException("SOCKS5 连接失败，错误码: " + reply));
            return;
        }
        
        // 跳过绑定地址信息
        int addrLen = 0;
        if (atyp == 0x01) {
            addrLen = 4; // IPv4
        } else if (atyp == 0x04) {
            addrLen = 16; // IPv6
        } else if (atyp == 0x03) {
            addrLen = msg.readByte(); // 域名长度
        }
        
        msg.skipBytes(addrLen + 2); // 地址 + 端口
        
        logger.info("SOCKS5 代理连接成功: {}:{} -> {}:{}", 
            proxyServer.getHost(), proxyServer.getPort(), targetHost, targetPort);
        
        // 移除当前 handler，让后续数据直接通过
        ctx.pipeline().remove(this);
        
        // 完成连接
        connectionFuture.complete(ctx.channel());
    }
    
    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        logger.error("SOCKS5 代理异常", cause);
        connectionFuture.completeExceptionally(cause);
        ctx.close();
    }
}
