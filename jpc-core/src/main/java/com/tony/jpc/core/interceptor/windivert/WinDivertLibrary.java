package com.tony.jpc.core.interceptor.windivert;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.win32.StdCallLibrary;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;

/**
 * WinDivert JNA 接口
 * <p>
 * C 语言原始定义参考：
 * https://github.com/basil00/WinDivert/releases
 */
public interface WinDivertLibrary extends StdCallLibrary {

    /**
     * WinDivert 层类型枚举
     * 对应 C 语言中的 WINDIVERT_LAYER
     */
    int WINDIVERT_LAYER_NETWORK = 0;      // Network layer (packet)
    int WINDIVERT_LAYER_NETWORK_FORWARD = 1; // Network layer (forwarded packet)
    int WINDIVERT_LAYER_FLOW = 2;         // Flow layer
    int WINDIVERT_LAYER_SOCKET = 3;       // Socket layer
    int WINDIVERT_LAYER_REFLECT = 4;      // Reflect layer

    /**
     * WinDivert 参数类型枚举
     * 对应 C 语言中的 WINDIVERT_PARAM
     */
    int WINDIVERT_PARAM_QUEUE_LENGTH = 0;    // Packet queue length
    int WINDIVERT_PARAM_QUEUE_TIME = 1;      // Packet queue time
    int WINDIVERT_PARAM_QUEUE_SIZE = 2;      // Packet queue size
    int WINDIVERT_PARAM_VERSION_MAJOR = 3;   // Driver version major
    int WINDIVERT_PARAM_VERSION_MINOR = 4;   // Driver version minor

    /**
     * WinDivertRecvEx / WinDivertSendEx 标志位
     * 对应 C 语言中的 WINDIVERT_FLAG_*
     */
    long WINDIVERT_FLAG_NONE = 0x0000L;           // 默认行为
    long WINDIVERT_FLAG_DEFRAGMENT = 0x0001L;     // 自动分片重组
    long WINDIVERT_FLAG_SNIFF = 0x0002L;          // 嗅探模式（不阻断）
    long WINDIVERT_FLAG_DROP = 0x0004L;           // 丢弃数据包
    long WINDIVERT_FLAG_RECV_ONLY = 0x0008L;      // 仅接收
    long WINDIVERT_FLAG_READ_ONLY = 0x0008L;      // 仅读取（同 RECV_ONLY）
    long WINDIVERT_FLAG_SEND_ONLY = 0x0010L;      // 仅发送
    long WINDIVERT_FLAG_WRITE_ONLY = 0x0010L;     // 仅写入（同 SEND_ONLY）
    long WINDIVERT_FLAG_NO_INSTALL = 0x0020L;     // 不自动安装驱动

    /**
     * WinDivertShutdown 关闭方式枚举
     * 对应 C 语言中的 WINDIVERT_SHUTDOWN
     */
    int WINDIVERT_SHUTDOWN_RECV = 0x1;     // 关闭接收操作
    int WINDIVERT_SHUTDOWN_SEND = 0x2;     // 关闭发送操作
    int WINDIVERT_SHUTDOWN_BOTH = 0x3;     // 同时关闭接收和发送（RECV | SEND）

    /**
     * WinDivert 库实例（延迟加载）
     * 注意：必须先调用 WinDivertLoader.load() 后才能使用
     */
    WinDivertLibrary INSTANCE = createInstance();

    /**
     * 创建 WinDivert 库实例
     * 由于 WinDivertLoader 已经通过 System.load() 加载了 DLL，
     * 这里只需要让 JNA 绑定到已加载的库即可
     */
    static WinDivertLibrary createInstance() {
        try {
            // 尝试加载，如果失败会在实际使用时抛出异常
            return Native.load("WinDivert", WinDivertLibrary.class);
        } catch (UnsatisfiedLinkError e) {
            // 如果 Native.load 失败，可能是因为 DLL 不在系统路径中
            // 这种情况下，应该确保 WinDivertLoader 已经正确加载了 DLL
            throw new RuntimeException("WinDivert 库加载失败。请确保已调用 WinDivertLoader.load()", e);
        }
    }

    /**
     * WinDivert 地址结构
     * 注意：这个结构体必须与 WinDivert.h 中的 WINDIVERT_ADDRESS 完全匹配
     * 总大小应该是 80 字节，布局如下：
     * <pre>
     *   偏移 0   : INT64  Timestamp
     *   偏移 8   : UINT32 位域（Layer:8 | Event:8 | Sniffed | Outbound | Loopback | Impostor | IPv6 | IPChecksum | TCPChecksum | UDPChecksum | Reserved1:8）
     *   偏移 12  : UINT32 Reserved2
     *   偏移 16  : 64 字节联合体（Network.IfIdx/SubIfIdx、Flow、Socket、Reflect）
     * </pre>
     * 位域必须在偏移 8 处，放在联合体之后会导致读到的 Outbound/Layer 恒为 0，
     * 注入时写入的标志位也落不到驱动真正读取的位置。
     */
    class WINDIVERT_ADDRESS extends Structure {
        public long Timestamp;               // 8 bytes - Packet's timestamp.

        // 位域字段打包到一个 int 中 (4 bytes)，位于偏移量 8 处
        // Layer:8, Event:8, Sniffed:1, Outbound:1, Loopback:1, Impostor:1,
        // IPv6:1, IPChecksum:1, TCPChecksum:1, UDPChecksum:1, Reserved1:8
        public int Flags;                    // 4 bytes - 包含所有位域

        public int Reserved2;                // 4 bytes - Reserved

        // 联合体部分 (64 bytes)，位于偏移量 16 处，包含 Network.IfIdx/SubIfIdx 等数据
        public byte[] Data = new byte[64];   // 用于存储 Network/Flow/Socket/Reflect 数据

        // 校验和标志位（位掩码）。按 WinDivert 约定，置位表示"该校验和有效"，而不是"请驱动重算"。
        // 手动构造的包只有在自行算好校验和之后才能置位；校验和为 0 时置位会被驱动按"有效"原样注入而被协议栈丢弃。
        public static final int FLAG_IP_CHECKSUM = 1 << 21;
        public static final int FLAG_TCP_CHECKSUM = 1 << 22;
        public static final int FLAG_UDP_CHECKSUM = 1 << 23;

        /**
         * 网络接口索引（Network.IfIdx，联合体首 4 字节，小端）。
         * 注入入站包时驱动要求这里是有效接口索引（从 1 开始），0 是无效值。
         */
        public int getIfIdx() {
            return (Data[0] & 0xFF) | ((Data[1] & 0xFF) << 8) | ((Data[2] & 0xFF) << 16) | ((Data[3] & 0xFF) << 24);
        }

        public void setIfIdx(int ifIdx) {
            Data[0] = (byte) ifIdx;
            Data[1] = (byte) (ifIdx >>> 8);
            Data[2] = (byte) (ifIdx >>> 16);
            Data[3] = (byte) (ifIdx >>> 24);
        }

        /**
         * 子接口索引（Network.SubIfIdx，联合体第 4~7 字节，小端）。
         */
        public int getSubIfIdx() {
            return (Data[4] & 0xFF) | ((Data[5] & 0xFF) << 8) | ((Data[6] & 0xFF) << 16) | ((Data[7] & 0xFF) << 24);
        }

        public void setSubIfIdx(int subIfIdx) {
            Data[4] = (byte) subIfIdx;
            Data[5] = (byte) (subIfIdx >>> 8);
            Data[6] = (byte) (subIfIdx >>> 16);
            Data[7] = (byte) (subIfIdx >>> 24);
        }

        // 便捷方法：获取 Layer
        public int getLayer() {
            return Flags & 0xFF;
        }

        // 便捷方法：获取 Event
        public int getEvent() {
            return (Flags >> 8) & 0xFF;
        }

        // 便捷方法：获取 Outbound
        public boolean isOutbound() {
            return ((Flags >> 17) & 0x01) != 0;
        }

        // 便捷方法：获取 Loopback
        public boolean isLoopback() {
            return ((Flags >> 18) & 0x01) != 0;
        }

        // 便捷方法：获取 IPv6
        public boolean isIPv6() {
            return ((Flags >> 20) & 0x01) != 0;
        }

        @Override
        protected List<String> getFieldOrder() {
            return Arrays.asList("Timestamp", "Flags", "Reserved2", "Data");
        }
    }

    /**
     * 打开 WinDivert 句柄
     * <p>
     * C 语言原型：
     * WINDIVERTEXPORT HANDLE WinDivertOpen(
     * __in        const char *filter,
     * __in        WINDIVERT_LAYER layer,
     * __in        INT16 priority,
     * __in        UINT64 flags);
     *
     * @param filter   过滤规则（C 字符串）
     * @param layer    层类型 (WINDIVERT_LAYER_NETWORK = 0, etc.)
     * @param priority 优先级 (-1000 to 1000)，对应 INT16
     * @param flags    标志位，对应 UINT64
     * @return WinDivert 句柄，失败返回 INVALID_HANDLE_VALUE
     */
    Pointer WinDivertOpen(String filter, int layer, short priority, long flags);

    /**
     * 接收数据包
     * <p>
     * C 语言原型：
     * WINDIVERTEXPORT BOOL WinDivertRecv(
     * __in        HANDLE handle,
     * __out_opt   VOID *pPacket,
     * __in        UINT packetLen,
     * __out_opt   UINT *pRecvLen,
     * __out_opt   WINDIVERT_ADDRESS *pAddr);
     *
     * @param handle    WinDivert 句柄
     * @param pPacket   数据包缓冲区（输出）
     * @param packetLen 缓冲区长度
     * @param pRecvLen  接收到的字节数（输出）
     * @param pAddr     地址结构（输出）
     * @return TRUE 成功，FALSE 失败
     */
    boolean WinDivertRecv(Pointer handle, ByteBuffer pPacket, int packetLen, int[] pRecvLen, WINDIVERT_ADDRESS pAddr);

    /**
     * 发送数据包（重新注入）
     * <p>
     * C 语言原型：
     * WINDIVERTEXPORT BOOL WinDivertSend(
     * __in        HANDLE handle,
     * __in        const VOID *pPacket,
     * __in        UINT packetLen,
     * __out_opt   UINT *pSendLen,
     * __in        const WINDIVERT_ADDRESS *pAddr);
     *
     * @param handle    WinDivert 句柄
     * @param pPacket   数据包
     * @param packetLen 数据包长度
     * @param pSendLen  发送的字节数（输出）
     * @param pAddr     地址结构
     * @return TRUE 成功，FALSE 失败
     */
    boolean WinDivertSend(Pointer handle, ByteBuffer pPacket, int packetLen, int[] pSendLen, WINDIVERT_ADDRESS pAddr);

    /**
     * 接收数据包（扩展版本，支持异步 I/O）
     * <p>
     * C 语言原型：
     * WINDIVERTEXPORT BOOL WinDivertRecvEx(
     * __in        HANDLE handle,
     * __out_opt   VOID *pPacket,
     * __in        UINT packetLen,
     * __out_opt   UINT *pRecvLen,
     * __in        UINT64 flags,
     * __out       WINDIVERT_ADDRESS *pAddr,
     * __inout_opt UINT *pAddrLen,
     * __inout_opt LPOVERLAPPED lpOverlapped);
     *
     * @param handle      WinDivert 句柄
     * @param pPacket     数据包缓冲区（输出）
     * @param packetLen   缓冲区长度
     * @param pRecvLen    接收到的字节数（输出）
     * @param flags       标志位（UINT64），0 表示默认行为
     * @param pAddr       地址结构（输出）
     * @param pAddrLen    地址结构长度（输入/输出），可为 null
     * @param lpOverlapped 重叠 I/O 结构，可为 null（同步调用时）
     * @return TRUE 成功，FALSE 失败
     */
    boolean WinDivertRecvEx(Pointer handle, ByteBuffer pPacket, int packetLen, int[] pRecvLen, 
                            long flags, WINDIVERT_ADDRESS pAddr, int[] pAddrLen, Pointer lpOverlapped);

    /**
     * 发送数据包（扩展版本，支持异步 I/O）
     * <p>
     * C 语言原型：
     * WINDIVERTEXPORT BOOL WinDivertSendEx(
     * __in        HANDLE handle,
     * __in        const VOID *pPacket,
     * __in        UINT packetLen,
     * __out_opt   UINT *pSendLen,
     * __in        UINT64 flags,
     * __in        const WINDIVERT_ADDRESS *pAddr,
     * __in        UINT addrLen,
     * __inout_opt LPOVERLAPPED lpOverlapped);
     *
     * @param handle      WinDivert 句柄
     * @param pPacket     数据包
     * @param packetLen   数据包长度
     * @param pSendLen    发送的字节数（输出）
     * @param flags       标志位（UINT64），0 表示默认行为
     * @param pAddr       地址结构
     * @param addrLen     地址结构长度（通常为 WINDIVERT_ADDRESS 的大小）
     * @param lpOverlapped 重叠 I/O 结构，可为 null（同步调用时）
     * @return TRUE 成功，FALSE 失败
     */
    boolean WinDivertSendEx(Pointer handle, ByteBuffer pPacket, int packetLen, int[] pSendLen,
                            long flags, WINDIVERT_ADDRESS pAddr, int addrLen, Pointer lpOverlapped);

    /**
     * 关闭 WinDivert 句柄
     *
     * @param handle WinDivert 句柄
     * @return TRUE 成功，FALSE 失败
     */
    boolean WinDivertClose(Pointer handle);

    /**
     * 关闭 WinDivert 句柄的接收或发送操作
     * <p>
     * 用于优雅地关闭 WinDivert 句柄，使得正在进行的 Recv/Send 操作能够完成。
     * 通常在调用 WinDivertClose 之前使用，以避免阻塞。
     * <p>
     * C 语言原型：
     * WINDIVERTEXPORT BOOL WinDivertShutdown(
     * __in        HANDLE handle,
     * __in        WINDIVERT_SHUTDOWN how);
     *
     * @param handle WinDivert 句柄
     * @param how    关闭方式：
     *               - WINDIVERT_SHUTDOWN_RECV: 关闭接收操作
     *               - WINDIVERT_SHUTDOWN_SEND: 关闭发送操作
     *               - WINDIVERT_SHUTDOWN_BOTH: 同时关闭接收和发送
     * @return TRUE 成功，FALSE 失败
     */
    boolean WinDivertShutdown(Pointer handle, int how);

    /**
     * 设置 WinDivert 句柄参数
     * <p>
     * C 语言原型：
     * WINDIVERTEXPORT BOOL WinDivertSetParam(
     * __in        HANDLE handle,
     * __in        WINDIVERT_PARAM param,
     * __in        UINT64 value);
     *
     * @param handle WinDivert 句柄
     * @param param  参数类型（WINDIVERT_PARAM_*）
     * @param value  参数值（UINT64）
     * @return TRUE 成功，FALSE 失败
     */
    boolean WinDivertSetParam(Pointer handle, int param, long value);

    /**
     * 获取 WinDivert 句柄参数
     * <p>
     * C 语言原型：
     * WINDIVERTEXPORT BOOL WinDivertGetParam(
     * __in        HANDLE handle,
     * __in        WINDIVERT_PARAM param,
     * __out       UINT64 *pValue);
     *
     * @param handle WinDivert 句柄
     * @param param  参数类型（WINDIVERT_PARAM_*）
     * @param pValue 参数值输出（UINT64，使用长度为1的数组）
     * @return TRUE 成功，FALSE 失败
     */
    boolean WinDivertGetParam(Pointer handle, int param, long[] pValue);
}
