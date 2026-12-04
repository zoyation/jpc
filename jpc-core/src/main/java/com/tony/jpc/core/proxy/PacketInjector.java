package com.tony.jpc.core.proxy;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.win32.StdCallLibrary;
import com.tony.jpc.core.interceptor.windivert.WinDivertLibrary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 网络数据包注入器。
 * <p>
 * 把目标服务器的响应数据构造成完整的 IP 包，通过 WinDivert 注入回网络栈。
 * 统一处理 TCP/UDP 两种协议，保证方向为入站（Outbound=0）。
 * <p>
 * 入站注入有两个 WinDivert 的硬性要求，缺一协议栈会静默丢弃注入包：
 * <ul>
 *   <li>地址里的 Network.IfIdx 必须是有效接口索引（从 1 开始）。全零地址的 IfIdx=0 是无效值，
 *       由调用方传入该连接出站时使用的接口，未知时按路由表解析；</li>
 *   <li>包内校验和必须正确，或对应校验和标志不置位。这里自行计算 IPv4/TCP/UDP 校验和并置位
 *       （WinDivert 约定：置位表示"校验和有效"，不是"请驱动重算"）。</li>
 * </ul>
 */
public class PacketInjector {

    private static final Logger logger = LoggerFactory.getLogger(PacketInjector.class);

    // TCP 标志位
    public static final int TCP_FIN = 0x01;
    public static final int TCP_SYN = 0x02;
    public static final int TCP_RST = 0x04;
    public static final int TCP_PSH = 0x08;
    public static final int TCP_ACK = 0x10;

    private static final int PROTOCOL_TCP = 6;
    private static final int PROTOCOL_UDP = 17;

    /** SYN|ACK 中通告给客户端的最大分段长度（以太网典型 MSS） */
    private static final int MSS = 1460;

    /** 路由解析结果缓存上限，超过后整体清空（仅用于拿不到出站接口索引的场景） */
    private static final int ROUTE_CACHE_MAX_SIZE = 4096;

    private final WinDivertLibrary instance;
    private final Pointer winDivertHandle;

    /** 目标地址 -> {IfIdx, SubIfIdx}，避免 UDP 这类没有会话的路径逐包查路由 */
    private final Map<String, int[]> routeCache = new ConcurrentHashMap<>();

    /** IP Helper API：按路由表查询到达目标地址所使用的接口 */
    interface Iphlpapi extends StdCallLibrary {
        Iphlpapi INSTANCE = Native.load("Iphlpapi", Iphlpapi.class);

        /**
         * DWORD GetBestInterfaceEx(struct sockaddr *pDestAddr, PDWORD pdwBestIfIndex);
         */
        int GetBestInterfaceEx(byte[] pDestAddr, int[] pdwBestIfIndex);
    }

    public PacketInjector(WinDivertLibrary instance, Pointer winDivertHandle) {
        this.instance = instance;
        this.winDivertHandle = winDivertHandle;
    }

    /**
     * 注入 TCP 数据包。
     *
     * @param src         源地址（原目标服务器）
     * @param dst         目的地址（原客户端）
     * @param seq         TCP 序号
     * @param ack         TCP 确认号
     * @param tcpFlags    TCP 标志位（如 SYN|ACK、PSH|ACK、FIN|ACK）
     * @param payload     TCP 负载（可为空）
     * @param inboundIfIdx    客户端发出该连接所用网卡 IfIdx；为 0 时按路由表解析
     * @param inboundSubIfIdx 对应的 SubIfIdx
     */
    public boolean injectTcp(InetSocketAddress src, InetSocketAddress dst,
                             long seq, long ack, int tcpFlags, byte[] payload,
                             int inboundIfIdx, int inboundSubIfIdx) {
        if (payload == null) {
            payload = new byte[0];
        }
        byte[] packet = buildIpPacket(src, dst, PROTOCOL_TCP,
                buildTcpHeader(src, dst, seq, ack, tcpFlags), payload);
        return send(packet, PROTOCOL_TCP, resolveInterface(src, inboundIfIdx, inboundSubIfIdx));
    }

    /**
     * 注入 UDP 数据包（没有会话可提供网卡索引，按源地址查路由）。
     *
     * @param src     源地址（原目标服务器）
     * @param dst     目的地址（原客户端）
     * @param payload UDP 负载
     */
    public boolean injectUdp(InetSocketAddress src, InetSocketAddress dst, byte[] payload) {
        byte[] packet = buildIpPacket(src, dst, PROTOCOL_UDP, buildUdpHeader(src, dst, payload.length), payload);
        return send(packet, PROTOCOL_UDP, resolveInterface(src, 0, 0));
    }

    /**
     * 按路由表查询到达 remote 的出接口索引，供拿不到出站网卡索引的调用方使用。
     *
     * @return IfIdx；查询失败返回 0
     */
    public int resolveInboundIfIdx(InetSocketAddress remote) {
        return resolveInterface(remote, 0, 0)[0];
    }

    /**
     * 确定入站注入使用的网卡索引。调用方给了有效值就用它，否则查路由表。
     */
    private int[] resolveInterface(InetSocketAddress remote, int ifIdx, int subIfIdx) {
        if (ifIdx > 0) {
            return new int[]{ifIdx, subIfIdx};
        }
        String key = remote.getAddress().getHostAddress();
        int[] cached = routeCache.get(key);
        if (cached == null) {
            int[] resolved = lookupBestInterface(remote.getAddress());
            if (resolved == null) {
                return new int[]{0, 0};
            }
            if (routeCache.size() >= ROUTE_CACHE_MAX_SIZE) {
                routeCache.clear();
            }
            routeCache.put(key, resolved);
            cached = resolved;
        }
        return cached;
    }

    /**
     * 调用 GetBestInterfaceEx 查询到达 dest 的出接口。
     *
     * @return {IfIdx, 0}；查询失败返回 null
     */
    static int[] lookupBestInterface(InetAddress dest) {
        if (dest.getAddress().length != 4) {
            return null;
        }
        // sockaddr_in（16 字节）：sin_family=AF_INET(2)，sin_port=0，sin_addr（网络字节序），sin_zero[8]
        byte[] sockaddr = new byte[16];
        sockaddr[0] = 0x02;
        System.arraycopy(dest.getAddress(), 0, sockaddr, 4, 4);
        int[] bestIfIndex = new int[1];
        int rc = Iphlpapi.INSTANCE.GetBestInterfaceEx(sockaddr, bestIfIndex);
        if (rc != 0 || bestIfIndex[0] <= 0) {
            logger.warn("GetBestInterfaceEx 查询 {} 的出接口失败，错误代码: {}, IfIdx: {}",
                    dest.getHostAddress(), rc, bestIfIndex[0]);
            return null;
        }
        return new int[]{bestIfIndex[0], 0};
    }

    /**
     * 构造入站地址并注入。Layer=0（NETWORK）、Outbound=0，校验和标志按实际已计算的协议置位。
     */
    private boolean send(byte[] packet, int protocol, int[] inboundInterface) {
        if (winDivertHandle == null) {
            logger.error("WinDivert 句柄为空，无法注入数据包");
            return false;
        }
        if (inboundInterface[0] <= 0) {
            logger.error("无法确定入站注入的网卡索引，放弃注入 {} 字节的包", packet.length);
            return false;
        }

        WinDivertLibrary.WINDIVERT_ADDRESS address = new WinDivertLibrary.WINDIVERT_ADDRESS();
        // 偏移 8 的位域：Layer=NETWORK(0)、Event=0、Outbound=0，仅置位已计算好的校验和
        address.Flags = WinDivertLibrary.WINDIVERT_ADDRESS.FLAG_IP_CHECKSUM
                | (protocol == PROTOCOL_TCP
                    ? WinDivertLibrary.WINDIVERT_ADDRESS.FLAG_TCP_CHECKSUM
                    : WinDivertLibrary.WINDIVERT_ADDRESS.FLAG_UDP_CHECKSUM);
        address.setIfIdx(inboundInterface[0]);
        address.setSubIfIdx(inboundInterface[1]);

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
     * 构造 IP 头（IPv4，20 字节固定长度），并填好 IP 与传输层校验和。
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

        byte[] srcAddr = src.getAddress().getAddress();
        byte[] dstAddr = dst.getAddress().getAddress();
        System.arraycopy(srcAddr, 0, packet, 12, 4);
        System.arraycopy(dstAddr, 0, packet, 16, 4);
        System.arraycopy(transportHeader, 0, packet, 20, transportHeader.length);
        System.arraycopy(payload, 0, packet, 20 + transportHeader.length, payload.length);

        fillChecksums(packet, protocol);
        return packet;
    }

    /**
     * 计算并写入 IPv4 头校验和（偏移 10）与传输层校验和（TCP/UDP 头偏移 16 处）。
     * 调用时两处校验和字段必须为 0。
     */
    static void fillChecksums(byte[] packet, int protocol) {
        putUint16(packet, 10, internetChecksum(packet, 0, 20));

        // 传输层校验和 = 伪头（源地址、目的地址、协议号、传输层长度）+ 传输层报文的反码和
        // 两部分各自已折叠为 16 位，相加后仍可能产生进位，必须再折叠一次才能取反
        long total = internetSum(packet, 12, 8)
                + protocol
                + (packet.length - 20)
                + internetSum(packet, 20, packet.length - 20);
        while ((total >> 16) != 0) {
            total = (total & 0xFFFF) + (total >> 16);
        }
        int transportChecksum = (int) (~total) & 0xFFFF;
        // UDP 规定计算结果为 0 时发送 0xFFFF（0 表示"未计算校验和"）；TCP 同样处理无副作用
        if (transportChecksum == 0) {
            transportChecksum = 0xFFFF;
        }
        // TCP 校验和字段在头部偏移 16，UDP 在偏移 6
        putUint16(packet, 20 + (protocol == PROTOCOL_TCP ? 16 : 6), transportChecksum);
    }

    /**
     * 因特网校验和（RFC 1071）：逐 16 位反码求和后取反。
     */
    static int internetChecksum(byte[] data, int offset, int length) {
        return (int) (~internetSum(data, offset, length)) & 0xFFFF;
    }

    /**
     * 逐 16 位反码求和（不取反），奇数长度末字节按高 8 位补 0 处理，结果折叠为 16 位。
     */
    static long internetSum(byte[] data, int offset, int length) {
        long sum = 0;
        int end = offset + length;
        int i = offset;
        for (; i + 1 < end; i += 2) {
            sum += ((data[i] & 0xFF) << 8) | (data[i + 1] & 0xFF);
        }
        if (i < end) {
            sum += (data[i] & 0xFF) << 8;
        }
        while ((sum >> 16) != 0) {
            sum = (sum & 0xFFFF) + (sum >> 16);
        }
        return sum;
    }

    private byte[] buildTcpHeader(InetSocketAddress src, InetSocketAddress dst,
                                  long seq, long ack, int tcpFlags) {
        // SYN|ACK 携带 MSS 选项（必须是 SYN 报文的第一个选项），头部因此为 24 字节
        boolean withMss = (tcpFlags & TCP_SYN) != 0;
        byte[] h = new byte[withMss ? 24 : 20];
        int srcPort = src.getPort();
        int dstPort = dst.getPort();
        h[0] = (byte) ((srcPort >> 8) & 0xFF);
        h[1] = (byte) (srcPort & 0xFF);
        h[2] = (byte) ((dstPort >> 8) & 0xFF);
        h[3] = (byte) (dstPort & 0xFF);
        putUint32(h, 4, seq);
        putUint32(h, 8, ack);
        h[12] = withMss ? (byte) 0x60 : (byte) 0x50; // 数据偏移 = 6（24 字节）或 5（20 字节）
        h[13] = (byte) tcpFlags;
        h[14] = (byte) 0xFF; // 窗口大小
        h[15] = (byte) 0xFF;
        h[16] = 0; // 校验和
        h[17] = 0;
        h[18] = 0; // 紧急指针
        h[19] = 0;
        if (withMss) {
            // 不带 MSS 选项时对端会按默认 536 字节分段，显式告知 1460（以太网典型值）
            h[20] = 0x02; // 选项类型 MSS
            h[21] = 0x04; // 选项长度
            putUint16(h, 22, MSS);
        }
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

    private static void putUint16(byte[] buf, int offset, int value) {
        buf[offset] = (byte) ((value >> 8) & 0xFF);
        buf[offset + 1] = (byte) (value & 0xFF);
    }
}
