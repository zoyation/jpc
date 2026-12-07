package com.tony.jpc.core.proxy;

import com.tony.jpc.common.model.ProxyServerConfig;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.socket.DatagramPacket;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;

/**
 * SOCKS5 UDP ASSOCIATE 握手处理器
 * <p>
 * 执行 SOCKS5 UDP ASSOCIATE 命令，建立 UDP 中继通道
 */
public class Socks5UdpAssociateHandler extends ChannelInboundHandlerAdapter {
    
    private static final Logger logger = LoggerFactory.getLogger(Socks5UdpAssociateHandler.class);
    
    private final ProxyServerConfig proxyServer;
    private final CompletableFuture<InetSocketAddress> future;
    
    private int step = 0; // 握手步骤: 0=认证方法选择, 1=认证, 2=UDP ASSOCIATE请求
    
    public Socks5UdpAssociateHandler(ProxyServerConfig proxyServer, CompletableFuture<InetSocketAddress> future) {
        this.proxyServer = proxyServer;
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
        ByteBuf buf = ctx.alloc().buffer(3);
        
        // VER=5, NMETHODS=1, METHODS=[0x00=无认证]
        buf.writeByte(0x05);
        buf.writeByte(0x01);
        buf.writeByte(0x00);
        
        // 如果有用户名密码，添加用户名密码认证方法
        if (proxyServer.getUsername() != null && !proxyServer.getUsername().isEmpty()) {
            buf.clear();
            buf.writeByte(0x05);
            buf.writeByte(0x02);
            buf.writeByte(0x00); // 无认证
            buf.writeByte(0x02); // 用户名密码认证
        }
        
        ctx.writeAndFlush(buf);
        step = 1;
        logger.debug("SOCKS5 UDP: 发送认证方法选择");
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
                // 处理 UDP ASSOCIATE 响应
                handleUdpAssociateResponse(ctx, buf);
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
            future.completeExceptionally(new RuntimeException("SOCKS5 UDP 认证方法响应数据不足"));
            ctx.close();
            return;
        }
        
        byte version = buf.readByte();
        byte method = buf.readByte();
        
        if (version != 0x05) {
            future.completeExceptionally(new RuntimeException("SOCKS5 UDP 版本不支持: " + version));
            ctx.close();
            return;
        }
        
        logger.debug("SOCKS5 UDP: 认证方法响应 - method={}", method);
        
        if (method == 0x00) {
            // 无需认证，直接发送 UDP ASSOCIATE 请求
            sendUdpAssociateRequest(ctx);
        } else if (method == 0x02) {
            // 需要用户名密码认证
            sendUsernamePasswordAuth(ctx);
        } else {
            future.completeExceptionally(new RuntimeException("SOCKS5 UDP 不支持的认证方法: " + method));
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
        logger.debug("SOCKS5 UDP: 发送用户名密码认证");
    }
    
    /**
     * 处理认证响应
     */
    private void handleAuthResponse(ChannelHandlerContext ctx, ByteBuf buf) {
        if (buf.readableBytes() < 2) {
            future.completeExceptionally(new RuntimeException("SOCKS5 UDP 认证响应数据不足"));
            ctx.close();
            return;
        }
        
        byte version = buf.readByte();
        byte status = buf.readByte();
        
        if (version != 0x01) {
            future.completeExceptionally(new RuntimeException("SOCKS5 UDP 认证版本错误"));
            ctx.close();
            return;
        }
        
        if (status != 0x00) {
            future.completeExceptionally(new RuntimeException("SOCKS5 UDP 认证失败"));
            ctx.close();
            return;
        }
        
        logger.debug("SOCKS5 UDP: 认证成功");
        sendUdpAssociateRequest(ctx);
    }
    
    /**
     * 发送 UDP ASSOCIATE 请求
     */
    private void sendUdpAssociateRequest(ChannelHandlerContext ctx) {
        ByteBuf buf = ctx.alloc().buffer(10);
        
        // VER=5, CMD=UDP ASSOCIATE, RSV=0, ATYP
        buf.writeByte(0x05);
        buf.writeByte(0x03); // UDP ASSOCIATE
        buf.writeByte(0x00); // RSV
        
        // ATYP=1 (IPv4), BND.ADDR=0.0.0.0, BND.PORT=0
        // 客户端不指定绑定地址和端口，由服务器决定
        buf.writeByte(0x01);
        buf.writeInt(0); // 0.0.0.0
        buf.writeShort(0); // port 0
        
        ctx.writeAndFlush(buf);
        step = 3;
        logger.debug("SOCKS5 UDP: 发送 UDP ASSOCIATE 请求");
    }
    
    /**
     * 处理 UDP ASSOCIATE 响应
     */
    private void handleUdpAssociateResponse(ChannelHandlerContext ctx, ByteBuf buf) {
        if (buf.readableBytes() < 4) {
            future.completeExceptionally(new RuntimeException("SOCKS5 UDP ASSOCIATE 响应数据不足"));
            ctx.close();
            return;
        }
        
        byte version = buf.readByte();
        byte reply = buf.readByte();
        byte rsv = buf.readByte();
        byte atyp = buf.readByte();
        
        if (version != 0x05) {
            future.completeExceptionally(new RuntimeException("SOCKS5 UDP 响应版本错误: " + version));
            ctx.close();
            return;
        }
        
        if (reply != 0x00) {
            String errorMsg = getSocks5ReplyErrorMessage(reply);
            logger.error("SOCKS5 UDP ASSOCIATE 失败 - 错误码: {}, 错误信息: {}", reply, errorMsg);
            future.completeExceptionally(new RuntimeException("SOCKS5 UDP ASSOCIATE 失败: " + errorMsg));
            ctx.close();
            return;
        }
        
        // 解析服务器返回的 UDP 中继地址
        InetSocketAddress udpRelayAddress = parseAddress(buf, atyp);
        
        if (udpRelayAddress == null) {
            future.completeExceptionally(new RuntimeException("SOCKS5 UDP 无法解析中继地址"));
            ctx.close();
            return;
        }
        
        logger.info("SOCKS5 UDP ASSOCIATE 成功 - UDP 中继地址: {}:{}", 
                udpRelayAddress.getHostString(), udpRelayAddress.getPort());
        
        // 移除握手处理器
        ctx.pipeline().remove(this);
        
        // 完成 future，返回 UDP 中继地址
        future.complete(udpRelayAddress);
    }
    
    /**
     * 解析地址
     */
    private InetSocketAddress parseAddress(ByteBuf buf, byte atyp) {
        try {
            if (atyp == 0x01) {
                // IPv4
                if (buf.readableBytes() < 6) {
                    return null;
                }
                byte[] addrBytes = new byte[4];
                buf.readBytes(addrBytes);
                int port = buf.readUnsignedShort();
                InetAddress address = InetAddress.getByAddress(addrBytes);
                return new InetSocketAddress(address, port);
                
            } else if (atyp == 0x04) {
                // IPv6
                if (buf.readableBytes() < 18) {
                    return null;
                }
                byte[] addrBytes = new byte[16];
                buf.readBytes(addrBytes);
                int port = buf.readUnsignedShort();
                InetAddress address = InetAddress.getByAddress(addrBytes);
                return new InetSocketAddress(address, port);
                
            } else if (atyp == 0x03) {
                // 域名
                if (buf.readableBytes() < 1) {
                    return null;
                }
                int domainLen = buf.readUnsignedByte();
                if (buf.readableBytes() < domainLen + 2) {
                    return null;
                }
                byte[] domainBytes = new byte[domainLen];
                buf.readBytes(domainBytes);
                int port = buf.readUnsignedShort();
                String domain = new String(domainBytes, StandardCharsets.UTF_8);
                return new InetSocketAddress(domain, port);
            }
        } catch (Exception e) {
            logger.error("解析 SOCKS5 UDP 地址失败", e);
        }
        
        return null;
    }
    
    /**
     * 获取 SOCKS5 响应错误码的中文描述
     */
    private String getSocks5ReplyErrorMessage(byte reply) {
        switch (reply) {
            case 0x00:
                return "成功";
            case 0x01:
                return "一般性失败";
            case 0x02:
                return "不允许的连接";
            case 0x03:
                return "网络不可达";
            case 0x04:
                return "主机不可达";
            case 0x05:
                return "连接被拒绝";
            case 0x06:
                return "TTL 过期";
            case 0x07:
                return "不支持的命令";
            case 0x08:
                return "不支持的地址类型";
            default:
                return "未知错误码";
        }
    }
    
    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        logger.error("SOCKS5 UDP ASSOCIATE 异常", cause);
        future.completeExceptionally(cause);
        ctx.close();
    }
}
