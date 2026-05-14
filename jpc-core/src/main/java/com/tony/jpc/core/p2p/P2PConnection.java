package com.tony.jpc.core.p2p;

import io.netty.bootstrap.Bootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.channel.*;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.DatagramPacket;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioDatagramChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetSocketAddress;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * P2P 连接
 * <p>
 * 管理单个对端的 P2P 连接，支持 TCP 和 UDP
 */
public class P2PConnection {
    
    private static final Logger logger = LoggerFactory.getLogger(P2PConnection.class);
    
    private final String peerId;
    private final String protocol; // TCP or UDP
    
    private CompletableFuture<P2PConnection> connectionFuture;
    private volatile boolean active = false;
    
    // TCP 连接
    private Channel tcpChannel;
    private EventLoopGroup tcpEventLoopGroup;
    
    // UDP 连接
    private Channel udpChannel;
    private EventLoopGroup udpEventLoopGroup;
    private InetSocketAddress peerUdpAddress;
    
    public P2PConnection(String peerId, String protocol) {
        this.peerId = peerId;
        this.protocol = protocol != null ? protocol.toUpperCase() : "TCP";
        this.connectionFuture = new CompletableFuture<>();
    }
    
    /**
     * 处理打洞响应
     */
    public void handleHolePunchResponse(JrpP2PMessage message) {
        logger.info("收到打洞响应: {}:{}, 协议: {}", 
                message.getAddress(), message.getPort(), message.getProtocol());
        
        String responseProtocol = message.getProtocol() != null ? message.getProtocol().toUpperCase() : "TCP";
        
        if ("TCP".equals(responseProtocol)) {
            establishTcpConnection(message.getAddress(), message.getPort());
        } else if ("UDP".equals(responseProtocol)) {
            establishUdpConnection(message.getAddress(), message.getPort());
        } else {
            logger.warn("不支持的协议类型: {}", responseProtocol);
            fail(new IllegalArgumentException("不支持的协议: " + responseProtocol));
        }
    }
    
    /**
     * 建立 TCP 连接
     */
    private void establishTcpConnection(String host, int port) {
        tcpEventLoopGroup = new NioEventLoopGroup(1);
        
        Bootstrap bootstrap = new Bootstrap();
        bootstrap.group(tcpEventLoopGroup)
                .channel(NioSocketChannel.class)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 5000)
                .option(ChannelOption.TCP_NODELAY, true)
                .handler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel ch) {
                        ch.pipeline().addLast(new TcpDataHandler());
                    }
                });
        
        bootstrap.connect(host, port).addListener((ChannelFutureListener) future -> {
            if (future.isSuccess()) {
                tcpChannel = future.channel();
                active = true;
                
                logger.info("TCP P2P 连接建立成功: {}:{} -> {}", 
                        tcpChannel.localAddress(), peerId, host + ":" + port);
                
                connectionFuture.complete(this);
                
                // 添加关闭监听
                tcpChannel.closeFuture().addListener(closeFuture -> {
                    active = false;
                    logger.warn("TCP P2P 连接已关闭: {}", peerId);
                });
                
            } else {
                logger.error("TCP P2P 连接失败: {}:{}", host, port, future.cause());
                fail(future.cause());
            }
        });
    }
    
    /**
     * 建立 UDP 连接
     */
    private void establishUdpConnection(String host, int port) {
        udpEventLoopGroup = new NioEventLoopGroup(1);
        
        try {
            peerUdpAddress = new InetSocketAddress(host, port);
            
            Bootstrap bootstrap = new Bootstrap();
            bootstrap.group(udpEventLoopGroup)
                    .channel(NioDatagramChannel.class)
                    .handler(new ChannelInboundHandlerAdapter() {
                        @Override
                        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
                            DatagramPacket packet = (DatagramPacket) msg;
                            try {
                                handleUdpData(packet);
                            } finally {
                                packet.release();
                            }
                        }
                        
                        @Override
                        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
                            logger.error("UDP 通道异常", cause);
                        }
                    });
            
            bootstrap.bind(0).addListener((ChannelFutureListener) future -> {
                if (future.isSuccess()) {
                    udpChannel = future.channel();
                    active = true;
                    
                    logger.info("UDP P2P 连接建立成功: {} -> {}", 
                            udpChannel.localAddress(), peerId);
                    
                    connectionFuture.complete(this);
                    
                } else {
                    logger.error("UDP P2P 连接绑定失败", future.cause());
                    fail(future.cause());
                }
            });
            
        } catch (Exception e) {
            logger.error("建立 UDP 连接失败", e);
            fail(e);
        }
    }
    
    /**
     * 发送数据
     */
    public void sendData(byte[] data) {
        if (!active) {
            logger.warn("P2P 连接未激活，无法发送数据: {}", peerId);
            return;
        }
        
        try {
            if ("TCP".equals(protocol) && tcpChannel != null && tcpChannel.isActive()) {
                ByteBuf buf = tcpChannel.alloc().buffer(data.length);
                buf.writeBytes(data);
                tcpChannel.writeAndFlush(buf);
                
            } else if ("UDP".equals(protocol) && udpChannel != null && udpChannel.isActive()) {
                ByteBuf buf = udpChannel.alloc().buffer(data.length);
                buf.writeBytes(data);
                DatagramPacket packet = new DatagramPacket(buf, peerUdpAddress);
                udpChannel.writeAndFlush(packet);
                
            } else {
                logger.warn("没有可用的传输通道: protocol={}, tcpActive={}, udpActive={}",
                        protocol,
                        tcpChannel != null && tcpChannel.isActive(),
                        udpChannel != null && udpChannel.isActive());
            }
            
        } catch (Exception e) {
            logger.error("发送数据失败: {}", peerId, e);
        }
    }
    
    /**
     * 处理 UDP 数据
     */
    private void handleUdpData(DatagramPacket packet) {
        byte[] data = new byte[packet.content().readableBytes()];
        packet.content().readBytes(data);
        
        logger.debug("收到 UDP 数据: {} bytes, 来自: {}", data.length, packet.sender());
        
        // TODO: 将数据传递给上层应用
    }
    
    /**
     * 获取连接 Future
     */
    public CompletableFuture<P2PConnection> getConnectionFuture() {
        return connectionFuture;
    }
    
    /**
     * 检查连接是否激活
     */
    public boolean isActive() {
        return active;
    }
    
    /**
     * 标记连接失败
     */
    public void fail(Throwable cause) {
        if (!connectionFuture.isDone()) {
            connectionFuture.completeExceptionally(cause);
        }
        active = false;
    }
    
    /**
     * 关闭连接
     */
    public void close() {
        logger.info("关闭 P2P 连接: {}", peerId);
        
        if (tcpChannel != null && tcpChannel.isActive()) {
            tcpChannel.close();
        }
        
        if (udpChannel != null && udpChannel.isActive()) {
            udpChannel.close();
        }
        
        if (tcpEventLoopGroup != null) {
            tcpEventLoopGroup.shutdownGracefully(0, 3, TimeUnit.SECONDS);
        }
        
        if (udpEventLoopGroup != null) {
            udpEventLoopGroup.shutdownGracefully(0, 3, TimeUnit.SECONDS);
        }
        
        active = false;
    }
    
    /**
     * TCP 数据处理器
     */
    private class TcpDataHandler extends ChannelInboundHandlerAdapter {
        
        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            ByteBuf buf = (ByteBuf) msg;
            try {
                byte[] data = new byte[buf.readableBytes()];
                buf.readBytes(data);
                
                logger.debug("收到 TCP 数据: {} bytes", data.length);
                
                // TODO: 将数据传递给上层应用
                
            } finally {
                buf.release();
            }
        }
        
        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
            logger.error("TCP 数据处理器异常", cause);
            ctx.close();
        }
    }
}
