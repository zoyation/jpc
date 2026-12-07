package com.tony.jpc.core.proxy;

import com.tony.jpc.common.model.ProxyServerConfig;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

/**
 * SOCKS5 握手处理器
 * <p>
 * 在已有的代理连接上执行 SOCKS5 协议握手，建立到目标地址的隧道
 */
public class Socks5HandshakeHandler extends ChannelInboundHandlerAdapter {
    
    private static final Logger logger = LoggerFactory.getLogger(Socks5HandshakeHandler.class);
    
    private final ProxyServerConfig proxyServer;
    private final String targetHost;
    private final int targetPort;
    private final CompletableFuture<Channel> future;
    
    private int step = 0; // 握手步骤: 0=认证方法选择, 1=认证, 2=连接请求
    
    public Socks5HandshakeHandler(ProxyServerConfig proxyServer, String targetHost, int targetPort, 
                                   CompletableFuture<Channel> future) {
        this.proxyServer = proxyServer;
        this.targetHost = targetHost;
        this.targetPort = targetPort;
        this.future = future;
    }
    
    @Override
    public void channelActive(ChannelHandlerContext ctx) throws Exception {
        // 连接激活后，发送认证方法选择
        sendAuthMethodSelection(ctx);
    }
    
    /**
     * 手动启动握手（用于连接已激活的情况）
     */
    public void startHandshake(Channel channel) {
        if (channel.isActive()) {
            sendAuthMethodSelection(channel.pipeline().context(this));
        }
    }
    
    /**
     * 步骤1: 发送认证方法选择
     */
    private void sendAuthMethodSelection(ChannelHandlerContext ctx) {
        // 判断是否需要用户名密码认证
        boolean needAuth = proxyServer.getUsername() != null && !proxyServer.getUsername().isEmpty();
        int methodCount = needAuth ? 2 : 1;
        
        ByteBuf buf = ctx.alloc().buffer(3 + (needAuth ? 1 : 0));
        
        // VER=5, NMETHODS, METHODS
        buf.writeByte(0x05);
        buf.writeByte((byte) methodCount);

        if (needAuth) {
            buf.writeByte(0x02); // 用户名密码认证
            buf.writeByte(0x00); // 无认证
        }else{
            buf.writeByte(0x00); // 无认证
        }
        
        ctx.writeAndFlush(buf);
        step = 1;
        logger.debug("SOCKS5: 发送认证方法选择, methods={}", methodCount);
    }
    
    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (!(msg instanceof ByteBuf)) {
            super.channelRead(ctx, msg);
            return;
        }
        ByteBuf buf = (ByteBuf) msg;
        
        try {
            if (step == 1) {
                // 处理认证方法响应
                handleAuthMethodResponse(ctx, buf);
            } else if (step == 2) {
                // 处理认证响应
                handleAuthResponse(ctx, buf);
            } else if (step == 3) {
                // 处理连接响应
                handleConnectResponse(ctx, buf);
            }
        } finally {
            buf.release();
        }
    }
    
    /**
     * 处理认证方法响应
     */
    private void handleAuthMethodResponse(ChannelHandlerContext ctx, ByteBuf buf) {
        if (buf.readableBytes() < 2) {
            future.completeExceptionally(new RuntimeException("SOCKS5 认证方法响应数据不足"));
            ctx.close();
            return;
        }
        
        byte version = buf.readByte();
        byte method = buf.readByte();
        
        if (version != 0x05) {
            future.completeExceptionally(new RuntimeException("SOCKS5 版本不支持: " + version));
            ctx.close();
            return;
        }
        
        logger.debug("SOCKS5: 认证方法响应 - method={}", method);
        
        if (method == 0x00) {
            // 无需认证，直接发送连接请求
            sendConnectRequest(ctx);
        } else if (method == 0x02) {
            // 需要用户名密码认证
            sendUsernamePasswordAuth(ctx);
        } else {
            future.completeExceptionally(new RuntimeException("SOCKS5 不支持的认证方法: " + method));
            ctx.close();
        }
    }
    
    /**
     * 发送用户名密码认证
     */
    private void sendUsernamePasswordAuth(ChannelHandlerContext ctx) {
        String username = proxyServer.getUsername();
        String password = proxyServer.getPassword();
        
        byte[] userBytes = username.getBytes(StandardCharsets.UTF_8);
        byte[] passBytes = password.getBytes(StandardCharsets.UTF_8);
        
        ByteBuf buf = ctx.alloc().buffer(3 + userBytes.length + passBytes.length);
        buf.writeByte(0x01); // 版本
        buf.writeByte((byte) userBytes.length);
        buf.writeBytes(userBytes);
        buf.writeByte((byte) passBytes.length);
        buf.writeBytes(passBytes);
        
        ctx.writeAndFlush(buf);
        step = 2;
        logger.debug("SOCKS5: 发送用户名密码认证");
    }
    
    /**
     * 处理认证响应
     */
    private void handleAuthResponse(ChannelHandlerContext ctx, ByteBuf buf) {
        if (buf.readableBytes() < 2) {
            future.completeExceptionally(new RuntimeException("SOCKS5 认证响应数据不足"));
            ctx.close();
            return;
        }
        
        byte version = buf.readByte();
        byte status = buf.readByte();
        
        if (version != 0x01) {
            future.completeExceptionally(new RuntimeException("SOCKS5 认证版本错误"));
            ctx.close();
            return;
        }
        
        if (status != 0x00) {
            future.completeExceptionally(new RuntimeException("SOCKS5 认证失败"));
            ctx.close();
            return;
        }
        
        logger.debug("SOCKS5: 认证成功");
        sendConnectRequest(ctx);
    }
    
    /**
     * 发送连接请求
     */
    private void sendConnectRequest(ChannelHandlerContext ctx) {
        ByteBuf buf = ctx.alloc().buffer();
        
        // VER=5, CMD=CONNECT, RSV=0, ATYP
        buf.writeByte(0x05);
        buf.writeByte(0x01); // CONNECT
        buf.writeByte(0x00); // RSV
        
        // 判断目标地址类型
        try {
            InetAddress address = InetAddress.getByName(targetHost);
            if (address.getHostAddress().equals(targetHost)) {
                // IPv4
                buf.writeByte(0x01);
                buf.writeBytes(address.getAddress());
            } else {
                // 域名
                byte[] hostBytes = targetHost.getBytes(StandardCharsets.UTF_8);
                buf.writeByte(0x03);
                buf.writeByte((byte) hostBytes.length);
                buf.writeBytes(hostBytes);
            }
        } catch (Exception e) {
            // 当作域名处理
            byte[] hostBytes = targetHost.getBytes(StandardCharsets.UTF_8);
            buf.writeByte(0x03);
            buf.writeByte((byte) hostBytes.length);
            buf.writeBytes(hostBytes);
        }
        
        buf.writeShort(targetPort);
        
        ctx.writeAndFlush(buf);
        step = 3;
        logger.debug("SOCKS5: 发送连接请求 -> {}:{}", targetHost, targetPort);
    }
    
    /**
     * 处理连接响应
     */
    private void handleConnectResponse(ChannelHandlerContext ctx, ByteBuf buf) {
        if (buf.readableBytes() < 4) {
            future.completeExceptionally(new RuntimeException("SOCKS5 连接响应数据不足"));
            ctx.close();
            return;
        }
        
        byte version = buf.readByte();
        byte reply = buf.readByte();
        byte rsv = buf.readByte();
        byte atyp = buf.readByte();
        
        if (version != 0x05) {
            future.completeExceptionally(new RuntimeException("SOCKS5 响应版本错误: " + version));
            ctx.close();
            return;
        }
        
        if (reply != 0x00) {
            String errorMsg = getSocks5ReplyErrorMessage(reply);
            logger.error("SOCKS5 连接失败 - 目标: {}:{}, 错误码: {}, 错误信息: {}",
                    targetHost, targetPort, reply, errorMsg);
            future.completeExceptionally(new RuntimeException("SOCKS5 连接失败: " + errorMsg + " (错误码: " + reply + ")"));
            ctx.close();
            return;
        }
        
        // 跳过剩余地址信息
        skipAddress(buf, atyp);
        
        logger.debug("SOCKS5 代理连接建立成功: {}:{} -> {}:{}", 
                proxyServer.getHost(), proxyServer.getPort(), targetHost, targetPort);
        
        // 移除握手处理器，连接已准备好传输数据
        ctx.pipeline().remove(this);
        
        // 完成 future
        future.complete(ctx.channel());
    }
    
    /**
     * 获取 SOCKS5 响应错误码的中文描述
     * 
     * @param reply SOCKS5 响应码
     * @return 错误描述
     */
    private String getSocks5ReplyErrorMessage(byte reply) {
        switch (reply) {
            case 0x00:
                return "成功";
            case 0x01:
                return "一般性失败（General SOCKS server failure）- 代理服务器内部错误";
            case 0x02:
                return "不允许的连接（Connection not allowed by ruleset）- 防火墙或访问控制拒绝";
            case 0x03:
                return "网络不可达（Network unreachable）- 目标网络无法访问";
            case 0x04:
                return "主机不可达（Host unreachable）- 目标主机无法访问";
            case 0x05:
                return "连接被拒绝（Connection refused）- 目标主机拒绝连接";
            case 0x06:
                return "TTL 过期（TTL expired）- 数据包生存时间到期";
            case 0x07:
                return "不支持的命令（Command not supported）- 代理服务器不支持 CONNECT 命令";
            case 0x08:
                return "不支持的地址类型（Address type not supported）- 不支持的地址格式";
            default:
                return "未知错误码";
        }
    }
    
    /**
     * 跳过地址字段
     */
    private void skipAddress(ByteBuf buf, byte atyp) {
        if (atyp == 0x01) {
            // IPv4: 4 bytes
            buf.skipBytes(4);
        } else if (atyp == 0x04) {
            // IPv6: 16 bytes
            buf.skipBytes(16);
        } else if (atyp == 0x03) {
            // 域名: 1 byte length + domain
            if (buf.readableBytes() > 0) {
                int domainLen = buf.readUnsignedByte();
                buf.skipBytes(domainLen);
            }
        }
        // 跳过端口
        buf.skipBytes(2);
    }
    
    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        logger.error("SOCKS5 握手异常", cause);
        future.completeExceptionally(cause);
        ctx.close();
    }
}
