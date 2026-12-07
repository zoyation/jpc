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
 * SOCKS4 握手处理器
 * <p>
 * 在已有的代理连接上执行 SOCKS4 协议握手，建立到目标地址的隧道
 */
public class Socks4HandshakeHandler extends ChannelInboundHandlerAdapter {
    
    private static final Logger logger = LoggerFactory.getLogger(Socks4HandshakeHandler.class);
    
    private final ProxyServerConfig proxyServer;
    private final String targetHost;
    private final int targetPort;
    private final CompletableFuture<Channel> future;
    
    public Socks4HandshakeHandler(ProxyServerConfig proxyServer, String targetHost, int targetPort,
                                   CompletableFuture<Channel> future) {
        this.proxyServer = proxyServer;
        this.targetHost = targetHost;
        this.targetPort = targetPort;
        this.future = future;
    }
    
    @Override
    public void channelActive(ChannelHandlerContext ctx) throws Exception {
        // 连接激活后，发送 SOCKS4 请求
        sendSocks4Request(ctx);
    }
    
    /**
     * 手动启动握手（用于连接已激活的情况）
     */
    public void startHandshake(Channel channel) {
        if (channel.isActive()) {
            sendSocks4Request(channel.pipeline().context(this));
        }
    }
    
    /**
     * 发送 SOCKS4 连接请求
     */
    private void sendSocks4Request(ChannelHandlerContext ctx) {
        ByteBuf buf = ctx.alloc().buffer();
        
        // VN=4, CD=1 (CONNECT)
        buf.writeByte(0x04);
        buf.writeByte(0x01);
        
        // DSTPORT
        buf.writeShort(targetPort);
        
        // DSTIP - SOCKS4 只支持 IPv4
        try {
            InetAddress address = InetAddress.getByName(targetHost);
            buf.writeBytes(address.getAddress());
        } catch (Exception e) {
            // SOCKS4 不支持域名，如果传入的是域名，使用 0.0.0.1 并在后面添加域名
            buf.writeBytes(new byte[]{0, 0, 0, 1});
        }
        
        // USERID - 空字符串
        buf.writeByte(0x00);
        
        // 如果是 SOCKS4A 且目标是域名，添加域名
        if (!isIpAddress(targetHost)) {
            byte[] hostBytes = targetHost.getBytes(StandardCharsets.UTF_8);
            buf.writeBytes(hostBytes);
            buf.writeByte(0x00);
        }
        
        ctx.writeAndFlush(buf);
        logger.debug("SOCKS4: 发送连接请求 -> {}:{}", targetHost, targetPort);
    }
    
    /**
     * 判断是否是 IP 地址
     */
    private boolean isIpAddress(String host) {
        try {
            InetAddress.getByName(host);
            return host.matches("\\d+\\.\\d+\\.\\d+\\.\\d+");
        } catch (Exception e) {
            return false;
        }
    }
    
    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (!(msg instanceof ByteBuf)) {
            super.channelRead(ctx, msg);
            return;
        }
        ByteBuf buf = (ByteBuf) msg;
        
        try {
            if (buf.readableBytes() < 8) {
                future.completeExceptionally(new RuntimeException("SOCKS4 响应数据不足"));
                ctx.close();
                return;
            }
            
            byte vn = buf.readByte();
            byte cd = buf.readByte();
            int dstPort = buf.readUnsignedShort();
            long dstIp = buf.readUnsignedInt();
            
            if (vn != 0x00) {
                future.completeExceptionally(new RuntimeException("SOCKS4 响应版本错误"));
                ctx.close();
                return;
            }
            
            if (cd != 0x5a) {
                String errorMsg;
                switch (cd) {
                    case 0x5b:
                        errorMsg = "请求被拒绝或失败";
                        break;
                    case 0x5c:
                        errorMsg = "请求失败，客户端不在 identd 可访问范围内";
                        break;
                    case 0x5d:
                        errorMsg = "请求失败，客户端用户名与 identd 报告的不一致";
                        break;
                    default:
                        errorMsg = "未知错误码: " + cd;
                }
                future.completeExceptionally(new RuntimeException("SOCKS4 连接失败: " + errorMsg));
                ctx.close();
                return;
            }
            
            logger.debug("SOCKS4 代理连接建立成功: {}:{} -> {}:{}",
                    proxyServer.getHost(), proxyServer.getPort(), targetHost, targetPort);
            
            // 移除握手处理器，连接已准备好传输数据
            ctx.pipeline().remove(this);
            
            // 完成 future
            future.complete(ctx.channel());
            
        } finally {
            buf.release();
        }
    }
    
    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        logger.error("SOCKS4 握手异常", cause);
        future.completeExceptionally(cause);
        ctx.close();
    }
}
