package com.tony.jpc.core.proxy;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.tony.jpc.core.interceptor.windivert.WinDivertLibrary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetSocketAddress;
import java.nio.ByteBuffer;

/**
 * 网络数据包注入器。
 * <p>
 * 把目标服务器的响应数据构造成完整的 IP 包，通过 WinDivert 注入回网络栈。
 * 统一处理 TCP/UDP 两种协议，保证方向为入站（Outbound=0），
 * 并置位校验和标志让驱动在注入前重新计算 IP/TCP/UDP 校验和。
 */
public class PacketInjector {

    private static final Logger logger = LoggerFactory.getLogger(PacketInjector.class);

    // TCP 标志位
    public static final int TCP_FIN = 0x01;
    public static final int TCP_SYN = 0x02;
    public static final int TCP_RST = 0x04;
    public static final int TCP_PSH = 0x08;
    public static final int TCP_ACK = 0x10;

    private final WinDivertLibrary instance;
    private final Pointer winDivertHandle;

    public PacketInjector(WinDivertLibrary instance, Pointer winDivertHandle) {
        this.instance = instance;
        this.winDivertHandle = winDivertHandle;
    }

    /**
     * 注入 TCP 数据包。
     *
     * @param src      源地址（原目标服务器）
     * @param dst      目的地址（原客户端）
     * @param seq      TCP 序号
     * @param ack      TCP 确认号
     * @param tcpFlags TCP 标志位（如 SYN|ACK、PSH|ACK、FIN|ACK）
     * @param payload  TCP 负载（可为空）
     */
    public boolean injectTcp(InetSocketAddress src, InetSocketAddress dst,
                             long seq, long ack, int tcpFlags, byte[] payload) {
        byte[] packet = buildIpPacket(src, dst, 6, buildTcpHeader(src, dst, seq, ack, tcpFlags), payload);
        int flags = WinDivertLibrary.WINDIVERT_ADDRESS.FLAG_IP_CHECKSUM
                | WinDivertLibrary.WINDIVERT_ADDRESS.FLAG_TCP_CHECKSUM;
        return send(packet, flags);
    }

    /**
     * 注入 UDP 数据包。
     *
     * @param src     源地址（原目标服务器）
     * @param dst     目的地址（原客户端）
     * @param payload UDP 负载
     */
    public boolean injectUdp(InetSocketAddress src, InetSocketAddress dst, byte[] payload) {
        byte[] packet = buildIpPacket(src, dst, 17, buildUdpHeader(src, dst, payload.length), payload);
        int flags = WinDivertLibrary.WINDIVERT_ADDRESS.FLAG_IP_CHECKSUM
                | WinDivertLibrary.WINDIVERT_ADDRESS.FLAG_UDP_CHECKSUM;
        return send(packet, flags);
    }

    private boolean send(byte[] packet, int addressFlags) {
        if (winDivertHandle == null) {
            logger.error("WinDivert 句柄为空，无法注入数据包");
            return false;
        }

        WinDivertLibrary.WINDIVERT_ADDRESS address = new WinDivertLibrary.WINDIVERT_ADDRESS();
        // Outbound=0 表示入站，加上校验和重算标志
        address.Flags = addressFlags;

        ByteBuffer buffer = ByteBuffer.allocateDirect(packet.length);
        buffer.put(packet);
        buffer.flip();

        int[] sendLen = new int[1];
        boolean success = instance.WinDivertSend(winDivertHandle, buffer, packet.length, sendLen, address);
        if (!success) {
            logger.error("注入数据包失败，错误代码: {}", Native.getLastError());
        }
        return success;
    }

    /**
     * 构造 IP 头（IPv4，20 字节固定长度）。
     */
    private byte[] buildIpPacket(InetSocketAddress src, InetSocketAddress dst,
                                 int protocol, byte[] transportHeader, byte[] payload) {
        int totalLength = 20 + transportHeader.length + payload.length;
        byte[] packet = new byte[totalLength];

        packet[0] = 0x45; // 版本 4 + 头部长度 5
        packet[1] = 0;    // DSCP/ECN
        packet[2] = (byte) ((totalLength >> 8) & 0xFF);
        packet[3] = (byte) (totalLength & 0xFF);
        packet[4] = 0;    // 标识
        packet[5] = 0;
        packet[6] = 0x40; // 标志 DF
        packet[7] = 0;
        packet[8] = 64;   // TTL
        packet[9] = (byte) protocol;
        packet[10] = 0;   // 校验和（由驱动重算）
        packet[11] = 0;

        byte[] srcAddr = src.getAddress().getAddress();
        byte[] dstAddr = dst.getAddress().getAddress();
        System.arraycopy(srcAddr, 0, packet, 12, 4);
        System.arraycopy(dstAddr, 0, packet, 16, 4);
        System.arraycopy(transportHeader, 0, packet, 20, transportHeader.length);
        System.arraycopy(payload, 0, packet, 20 + transportHeader.length, payload.length);

        return packet;
    }

    private byte[] buildTcpHeader(InetSocketAddress src, InetSocketAddress dst,
                                  long seq, long ack, int tcpFlags) {
        byte[] h = new byte[20];
        int srcPort = src.getPort();
        int dstPort = dst.getPort();
        h[0] = (byte) ((srcPort >> 8) & 0xFF);
        h[1] = (byte) (srcPort & 0xFF);
        h[2] = (byte) ((dstPort >> 8) & 0xFF);
        h[3] = (byte) (dstPort & 0xFF);
        putUint32(h, 4, seq);
        putUint32(h, 8, ack);
        h[12] = 0x50; // 数据偏移 = 5（20 字节）
        h[13] = (byte) tcpFlags;
        h[14] = (byte) 0xFF; // 窗口大小
        h[15] = (byte) 0xFF;
        h[16] = 0; // 校验和（由驱动重算）
        h[17] = 0;
        h[18] = 0; // 紧急指针
        h[19] = 0;
        return h;
    }

    private byte[] buildUdpHeader(InetSocketAddress src, InetSocketAddress dst, int payloadLength) {
        byte[] h = new byte[8];
        int srcPort = src.getPort();
        int dstPort = dst.getPort();
        h[0] = (byte) ((srcPort >> 8) & 0xFF);
        h[1] = (byte) (srcPort & 0xFF);
        h[2] = (byte) ((dstPort >> 8) & 0xFF);
        h[3] = (byte) (dstPort & 0xFF);
        int udpLength = 8 + payloadLength;
        h[4] = (byte) ((udpLength >> 8) & 0xFF);
        h[5] = (byte) (udpLength & 0xFF);
        h[6] = 0; // 校验和（由驱动重算）
        h[7] = 0;
        return h;
    }

    private void putUint32(byte[] buf, int offset, long value) {
        buf[offset] = (byte) ((value >> 24) & 0xFF);
        buf[offset + 1] = (byte) ((value >> 16) & 0xFF);
        buf[offset + 2] = (byte) ((value >> 8) & 0xFF);
        buf[offset + 3] = (byte) (value & 0xFF);
    }
}
