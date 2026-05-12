package com.tony.jpc.core.proxy;

import com.sun.jna.Pointer;
import com.tony.jpc.core.interceptor.windivert.WinDivertLibrary;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetSocketAddress;
import java.nio.ByteBuffer;

/**
 * 代理数据转发处理器
 * <p>
 * 负责将目标服务器的响应数据通过 WinDivert 注入回网络栈
 */
public class ProxyDataForwarder extends ChannelInboundHandlerAdapter {
    
    private static final Logger logger = LoggerFactory.getLogger(ProxyDataForwarder.class);
    
    private final WinDivertLibrary winDivertInstance;
    private final Pointer winDivertHandle;
    private final InetSocketAddress originalSrcAddr;
    private final InetSocketAddress originalDstAddr;
    private final String protocol; // "TCP" or "UDP"
    
    public ProxyDataForwarder(WinDivertLibrary winDivertInstance, Pointer winDivertHandle,
                               InetSocketAddress originalSrcAddr, 
                               InetSocketAddress originalDstAddr,
                               String protocol) {
        this.winDivertInstance = winDivertInstance;
        this.winDivertHandle = winDivertHandle;
        this.originalSrcAddr = originalSrcAddr;
        this.originalDstAddr = originalDstAddr;
        this.protocol = protocol;
    }
    
    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (msg instanceof ByteBuf) {
            ByteBuf byteBuf = (ByteBuf) msg;
            
            try {
                // 读取响应数据
                int dataLength = byteBuf.readableBytes();
                if (dataLength == 0) {
                    return;
                }
                
                byte[] responseData = new byte[dataLength];
                byteBuf.readBytes(responseData);
                
                logger.debug("收到代理响应数据: {} bytes", dataLength);
                
                // 将响应数据注入回网络栈
                injectResponseToNetworkStack(responseData, dataLength);
                
            } finally {
                byteBuf.release();
            }
        }
    }
    
    /**
     * 将响应数据注入回网络栈
     * <p>
     * 注意：这是一个简化的实现，实际的 TCP 响应注入需要：
     * 1. 构造正确的 IP 头和 TCP/UDP 头
     * 2. 设置正确的源/目的地址和端口（需要交换）
     * 3. 计算校验和
     * 4. 处理 TCP 序列号和确认号
     */
    private void injectResponseToNetworkStack(byte[] responseData, int dataLength) {
        try {
            // 构造完整的数据包（IP头 + TCP/UDP头 + 数据）
            byte[] packet = buildResponsePacket(responseData, dataLength);
            
            if (packet == null) {
                logger.warn("构造响应数据包失败");
                return;
            }
            
            // 创建 WinDivert 地址结构
            WinDivertLibrary.WINDIVERT_ADDRESS address = new WinDivertLibrary.WINDIVERT_ADDRESS();
            
            // 设置方向为入站（inbound），因为这是响应数据
            // Flags 位域：Outbound 是第 17 位（从 0 开始）
            // inbound 意味着 Outbound = 0，所以不需要设置
            address.Flags = 0; // 默认就是 inbound
            
            // 转换为 ByteBuffer
            ByteBuffer buffer = ByteBuffer.allocateDirect(packet.length);
            buffer.put(packet);
            buffer.flip();
            
            // 通过 WinDivert 注入数据包
            int[] sendLen = new int[1];
            boolean success = winDivertInstance.WinDivertSend(
                    winDivertHandle,
                    buffer,
                    packet.length,
                    sendLen,
                    address
            );
            
            if (success) {
                logger.debug("成功注入响应数据包: {} bytes", sendLen[0]);
            } else {
                logger.error("注入响应数据包失败");
            }
            
        } catch (Exception e) {
            logger.error("注入响应数据到网络栈失败", e);
        }
    }
    
    /**
     * 构造响应数据包
     * <p>
     * 响应数据包需要将源地址和目的地址交换：
     * - 源地址：原来的目的地址（目标服务器）
     * - 目的地址：原来的源地址（本地客户端）
     */
    private byte[] buildResponsePacket(byte[] responseData, int dataLength) {
        try {
            int ipHeaderLength = 20; // IPv4 头部固定长度
            int transportHeaderLength;
            byte[] transportHeader;
            
            if ("TCP".equals(protocol)) {
                transportHeaderLength = 20; // TCP 头部最小长度
                transportHeader = buildTcpHeader(responseData, dataLength);
            } else if ("UDP".equals(protocol)) {
                transportHeaderLength = 8; // UDP 头部固定长度
                transportHeader = buildUdpHeader(responseData, dataLength);
            } else {
                logger.warn("不支持的协议类型: {}", protocol);
                return null;
            }
            
            int totalLength = ipHeaderLength + transportHeaderLength + dataLength;
            byte[] packet = new byte[totalLength];
            
            // 构造 IP 头
            buildIpHeader(packet, ipHeaderLength, transportHeaderLength + dataLength);
            
            // 复制传输层头
            System.arraycopy(transportHeader, 0, packet, ipHeaderLength, transportHeaderLength);
            
            // 复制数据
            System.arraycopy(responseData, 0, packet, ipHeaderLength + transportHeaderLength, dataLength);
            
            return packet;
            
        } catch (Exception e) {
            logger.error("构造响应数据包异常", e);
            return null;
        }
    }
    
    /**
     * 构造 IP 头
     */
    private void buildIpHeader(byte[] packet, int ipHeaderLength, int payloadLength) {
        int totalLength = ipHeaderLength + payloadLength;
        
        // 版本和头部长度 (Version=4, IHL=5)
        packet[0] = (byte) 0x45;
        
        // 服务类型
        packet[1] = 0;
        
        // 总长度
        packet[2] = (byte) ((totalLength >> 8) & 0xFF);
        packet[3] = (byte) (totalLength & 0xFF);
        
        // 标识、标志、片偏移（简化处理）
        packet[4] = 0;
        packet[5] = 0;
        
        // TTL
        packet[6] = 64;
        
        // 协议 (TCP=6, UDP=17)
        packet[7] = "TCP".equals(protocol) ? (byte) 6 : (byte) 17;
        
        // 头部校验和（设为0，由系统计算）
        packet[8] = 0;
        packet[9] = 0;
        
        // 源地址（目标服务器地址）- 注意这里需要交换
        byte[] srcAddr = originalDstAddr.getAddress().getAddress();
        System.arraycopy(srcAddr, 0, packet, 12, 4);
        
        // 目的地址（本地客户端地址）
        byte[] dstAddr = originalSrcAddr.getAddress().getAddress();
        System.arraycopy(dstAddr, 0, packet, 16, 4);
    }
    
    /**
     * 构造 TCP 头
     */
    private byte[] buildTcpHeader(byte[] data, int dataLength) {
        byte[] tcpHeader = new byte[20];
        
        // 源端口（目标服务器端口）
        int srcPort = originalDstAddr.getPort();
        tcpHeader[0] = (byte) ((srcPort >> 8) & 0xFF);
        tcpHeader[1] = (byte) (srcPort & 0xFF);
        
        // 目的端口（本地客户端端口）
        int dstPort = originalSrcAddr.getPort();
        tcpHeader[2] = (byte) ((dstPort >> 8) & 0xFF);
        tcpHeader[3] = (byte) (dstPort & 0xFF);
        
        // 序列号和确认号（简化处理，实际需要从原始连接中获取）
        // 这里使用随机值，实际应用中需要维护连接状态
        int seqNum = 0;
        int ackNum = 0;
        
        tcpHeader[4] = (byte) ((seqNum >> 24) & 0xFF);
        tcpHeader[5] = (byte) ((seqNum >> 16) & 0xFF);
        tcpHeader[6] = (byte) ((seqNum >> 8) & 0xFF);
        tcpHeader[7] = (byte) (seqNum & 0xFF);
        
        tcpHeader[8] = (byte) ((ackNum >> 24) & 0xFF);
        tcpHeader[9] = (byte) ((ackNum >> 16) & 0xFF);
        tcpHeader[10] = (byte) ((ackNum >> 8) & 0xFF);
        tcpHeader[11] = (byte) (ackNum & 0xFF);
        
        // 数据偏移和标志 (Data Offset=5, Flags=ACK+PSH)
        tcpHeader[12] = (byte) 0x50;
        tcpHeader[13] = (byte) 0x18; // ACK + PSH
        
        // 窗口大小
        tcpHeader[14] = (byte) 0xFF;
        tcpHeader[15] = (byte) 0xFF;
        
        // 校验和（设为0，由系统计算）
        tcpHeader[16] = 0;
        tcpHeader[17] = 0;
        
        // 紧急指针
        tcpHeader[18] = 0;
        tcpHeader[19] = 0;
        
        return tcpHeader;
    }
    
    /**
     * 构造 UDP 头
     */
    private byte[] buildUdpHeader(byte[] data, int dataLength) {
        byte[] udpHeader = new byte[8];
        int udpLength = 8 + dataLength;
        
        // 源端口（目标服务器端口）
        int srcPort = originalDstAddr.getPort();
        udpHeader[0] = (byte) ((srcPort >> 8) & 0xFF);
        udpHeader[1] = (byte) (srcPort & 0xFF);
        
        // 目的端口（本地客户端端口）
        int dstPort = originalSrcAddr.getPort();
        udpHeader[2] = (byte) ((dstPort >> 8) & 0xFF);
        udpHeader[3] = (byte) (dstPort & 0xFF);
        
        // 长度
        udpHeader[4] = (byte) ((udpLength >> 8) & 0xFF);
        udpHeader[5] = (byte) (udpLength & 0xFF);
        
        // 校验和（设为0，可选）
        udpHeader[6] = 0;
        udpHeader[7] = 0;
        
        return udpHeader;
    }
    
    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        logger.error("代理数据转发异常", cause);
        ctx.close();
    }
}
