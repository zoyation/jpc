package com.tony.jpc.core.proxy;

import com.tony.jpc.common.model.ProxyServerConfig;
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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * SOCKS5 UDP 中继管理器
 * <p>
 * 管理 SOCKS5 UDP ASSOCIATE 连接，处理 UDP 数据包的封装和解封装
 */
public class Socks5UdpRelayManager {

    /**
     * UDP 响应回调：把目标返回的数据报交给拦截器注入回网络栈。
     */
    @FunctionalInterface
    public interface UdpResponseCallback {
        void onResponse(InetSocketAddress clientAddr, InetSocketAddress targetAddr, byte[] data);
    }
    
    private static final Logger logger = LoggerFactory.getLogger(Socks5UdpRelayManager.class);
    
    private final ProxyServerConfig proxyServer;
    private final EventLoopGroup tcpEventLoopGroup;
    private final EventLoopGroup udpEventLoopGroup;
    private final UdpResponseCallback responseCallback;
    
    // UDP 中继地址缓存 (key: proxyServer, value: relayAddress)
    private InetSocketAddress udpRelayAddress;
    
    // TCP 控制连接（用于保持 UDP ASSOCIATE）
    private Channel tcpControlChannel;
    
    // UDP 客户端通道
    private Channel udpClientChannel;
    
    // 目标地址到客户端地址的映射 (key: "targetHost:targetPort", value: clientAddr)
    // 用于把 SOCKS5 UDP 响应（只回显目标地址）关联回原始客户端
    private final ConcurrentHashMap<String, InetSocketAddress> clientByTarget = new ConcurrentHashMap<>();
    
    public Socks5UdpRelayManager(ProxyServerConfig proxyServer, UdpResponseCallback responseCallback) {
        this.proxyServer = proxyServer;
        this.responseCallback = responseCallback;
        this.tcpEventLoopGroup = new NioEventLoopGroup(1);
        this.udpEventLoopGroup = new NioEventLoopGroup(1);
    }
    
    /**
     * 初始化 UDP 中继连接
     */
    public CompletableFuture<Void> initialize() {
        CompletableFuture<Void> future = new CompletableFuture<>();
        
        // 第一步：建立 TCP 控制连接并执行 UDP ASSOCIATE
        establishUdpAssociate().thenAccept(relayAddress -> {
            this.udpRelayAddress = relayAddress;
            
            // 第二步：创建 UDP 客户端通道
            createUdpClientChannel().thenRun(() -> {
                logger.info("SOCKS5 UDP 中继初始化成功 - 中继地址: {}:{}", 
                        relayAddress.getHostString(), relayAddress.getPort());
                future.complete(null);
            }).exceptionally(ex -> {
                logger.error("创建 UDP 客户端通道失败", ex);
                future.completeExceptionally(ex);
                return null;
            });
            
        }).exceptionally(ex -> {
            logger.error("UDP ASSOCIATE 失败", ex);
            future.completeExceptionally(ex);
            return null;
        });
        
        return future;
    }
    
    /**
     * 建立 UDP ASSOCIATE
     */
    private CompletableFuture<InetSocketAddress> establishUdpAssociate() {
        CompletableFuture<InetSocketAddress> future = new CompletableFuture<>();
        
        Bootstrap bootstrap = new Bootstrap();
        bootstrap.group(tcpEventLoopGroup)
            .channel(NioSocketChannel.class)
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, proxyServer.getConnectTimeout())
            .handler(new ChannelInitializer<SocketChannel>() {
                @Override
                protected void initChannel(SocketChannel ch) {
                    Socks5UdpAssociateHandler handler = new Socks5UdpAssociateHandler(proxyServer, future);
                    ch.pipeline().addLast(handler);
                }
            });
        
        bootstrap.connect(proxyServer.getHost(), proxyServer.getPort())
            .addListener((ChannelFutureListener) f -> {
                if (!f.isSuccess()) {
                    future.completeExceptionally(f.cause());
                    logger.error("连接到代理服务器失败: {}:{}", 
                            proxyServer.getHost(), proxyServer.getPort(), f.cause());
                } else {
                    tcpControlChannel = f.channel();
                    logger.debug("TCP 控制连接已建立");
                    
                    // 添加关闭监听器
                    tcpControlChannel.closeFuture().addListener(closeFuture -> {
                        logger.warn("TCP 控制连接已关闭，UDP 中继将不可用");
                        udpRelayAddress = null;
                    });
                }
            });
        
        return future;
    }
    
    /**
     * 创建 UDP 客户端通道
     */
    private CompletableFuture<Void> createUdpClientChannel() {
        CompletableFuture<Void> future = new CompletableFuture<>();
        
        Bootstrap bootstrap = new Bootstrap();
        bootstrap.group(udpEventLoopGroup)
            .channel(NioDatagramChannel.class)
            .handler(new ChannelInboundHandlerAdapter() {
                @Override
                public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
                    DatagramPacket packet = (DatagramPacket) msg;
                    try {
                        handleUdpResponse(packet);
                    } finally {
                        packet.release();
                    }
                }
                
                @Override
                public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
                    logger.error("UDP 客户端异常", cause);
                }
            });
        
        // 绑定到任意端口
        bootstrap.bind(0).addListener((ChannelFutureListener) f -> {
            if (!f.isSuccess()) {
                future.completeExceptionally(f.cause());
                logger.error("绑定 UDP 客户端失败", f.cause());
            } else {
                udpClientChannel = f.channel();
                logger.debug("UDP 客户端通道已创建");
                future.complete(null);
            }
        });
        
        return future;
    }
    
    /**
     * 发送 UDP 数据包
     *
     * @param clientAddr 原始客户端地址（用于响应回注）
     * @param targetHost 目标主机
     * @param targetPort 目标端口
     * @param data       UDP 数据
     */
    public void sendUdpPacket(InetSocketAddress clientAddr, String targetHost, int targetPort, byte[] data) {
        if (udpRelayAddress == null || udpClientChannel == null) {
            logger.error("UDP 中继未初始化");
            return;
        }
        
        try {
            // 保存目标地址到客户端地址的映射，用于响应回注
            clientByTarget.put(targetHost + ":" + targetPort, clientAddr);
            
            // 构造 SOCKS5 UDP 数据包格式
            // +----+------+------+----------+----------+----------+
            // |RSV | FRAG | ATYP | DST.ADDR | DST.PORT |   DATA   |
            // +----+------+------+----------+----------+----------+
            // | 2  |  1   |  1   | Variable |    2     | Variable |
            // +----+------+------+----------+----------+----------+
            
            ByteBuf buf = udpClientChannel.alloc().buffer();
            
            // RSV = 0
            buf.writeShort(0);
            // FRAG = 0
            buf.writeByte(0);
            // ATYP = 1 (IPv4)
            buf.writeByte(1);
            // DST.ADDR
            byte[] addrBytes = java.net.InetAddress.getByName(targetHost).getAddress();
            buf.writeBytes(addrBytes);
            // DST.PORT
            buf.writeShort(targetPort);
            // DATA
            buf.writeBytes(data);
            
            // 发送到 UDP 中继地址
            DatagramPacket packet = new DatagramPacket(buf, udpRelayAddress);
            udpClientChannel.writeAndFlush(packet).addListener(future -> {
                if (!future.isSuccess()) {
                    logger.error("发送 UDP 数据包失败", future.cause());
                } else {
                    logger.debug("UDP 数据包已发送: {} -> {}:{}", 
                            clientAddr, targetHost, targetPort);
                }
            });
            
        } catch (Exception e) {
            logger.error("构造 UDP 数据包失败", e);
        }
    }
    
    /**
     * 处理 UDP 响应
     */
    private void handleUdpResponse(DatagramPacket packet) {
        ByteBuf buf = packet.content();
        InetSocketAddress sender = packet.sender();
        
        try {
            // 验证是否来自 UDP 中继地址
            if (!sender.equals(udpRelayAddress)) {
                logger.debug("收到非中继地址的 UDP 数据包: {}", sender);
                return;
            }
            
            // 解析 SOCKS5 UDP 数据包头部
            if (buf.readableBytes() < 10) {
                logger.debug("UDP 数据包太短");
                return;
            }
            
            // 跳过 RSV (2 bytes)
            buf.skipBytes(2);
            // FRAG (1 byte)
            byte frag = buf.readByte();
            if (frag != 0) {
                logger.debug("不支持的分片 UDP 数据包: frag={}", frag);
                return;
            }
            // ATYP (1 byte)
            byte atyp = buf.readByte();
            
            // 解析目标地址
            String targetHost;
            int targetPort;
            
            if (atyp == 1) {
                // IPv4
                byte[] addrBytes = new byte[4];
                buf.readBytes(addrBytes);
                targetHost = java.net.InetAddress.getByAddress(addrBytes).getHostAddress();
                targetPort = buf.readUnsignedShort();
            } else if (atyp == 3) {
                // 域名
                int domainLen = buf.readUnsignedByte();
                byte[] domainBytes = new byte[domainLen];
                buf.readBytes(domainBytes);
                targetHost = new String(domainBytes, java.nio.charset.StandardCharsets.UTF_8);
                targetPort = buf.readUnsignedShort();
            } else if (atyp == 4) {
                // IPv6
                byte[] addrBytes = new byte[16];
                buf.readBytes(addrBytes);
                targetHost = java.net.InetAddress.getByAddress(addrBytes).getHostAddress();
                targetPort = buf.readUnsignedShort();
            } else {
                logger.debug("不支持的地址类型: {}", atyp);
                return;
            }
            
            // 读取数据
            int dataLength = buf.readableBytes();
            byte[] data = new byte[dataLength];
            buf.readBytes(data);
            
            logger.debug("收到 UDP 响应: {}:{} -> 本地, 数据长度: {}", 
                    targetHost, targetPort, dataLength);
            
            // 关联回原始客户端并注入回网络栈
            InetSocketAddress clientAddr = clientByTarget.get(targetHost + ":" + targetPort);
            if (clientAddr == null) {
                logger.debug("无法找到 UDP 响应对应的客户端: {}:{}", targetHost, targetPort);
                return;
            }
            
            if (responseCallback != null) {
                InetSocketAddress targetAddr = new InetSocketAddress(targetHost, targetPort);
                responseCallback.onResponse(clientAddr, targetAddr, data);
            }
            
        } catch (Exception e) {
            logger.error("处理 UDP 响应失败", e);
        }
    }
    
    /**
     * 关闭 UDP 中继
     */
    public void shutdown() {
        logger.info("关闭 SOCKS5 UDP 中继");
        
        if (tcpControlChannel != null && tcpControlChannel.isActive()) {
            tcpControlChannel.close();
        }
        
        if (udpClientChannel != null && udpClientChannel.isActive()) {
            udpClientChannel.close();
        }
        
        if (tcpEventLoopGroup != null) {
            tcpEventLoopGroup.shutdownGracefully(0, 5, TimeUnit.SECONDS);
        }
        
        if (udpEventLoopGroup != null) {
            udpEventLoopGroup.shutdownGracefully(0, 5, TimeUnit.SECONDS);
        }
        
        clientByTarget.clear();
        udpRelayAddress = null;
        
        logger.info("SOCKS5 UDP 中继已关闭");
    }
}
