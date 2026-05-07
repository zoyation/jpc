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
 * WINDIVERTEXPORT HANDLE WinDivertOpen(
 * __in        const char *filter,
 * __in        WINDIVERT_LAYER layer,
 * __in        INT16 priority,
 * __in        UINT64 flags);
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
     * 总大小应该是 80 字节
     */
    class WINDIVERT_ADDRESS extends Structure {
        public long Timestamp;               // 8 bytes - Packet's timestamp.

        // 位域字段打包到一个 int 中 (4 bytes)
        // Layer:8, Event:8, Sniffed:1, Outbound:1, Loopback:1, Impostor:1, 
        // IPv6:1, IPChecksum:1, TCPChecksum:1, UDPChecksum:1, Reserved1:8
        public int Flags;                    // 4 bytes - 包含所有位域

        public int Reserved2;                // 4 bytes - Reserved

        // 联合体部分 - 在 JNA 中我们使用字节数组来表示联合体的空间 (64 bytes)
        public byte[] Data = new byte[64];   // 用于存储 Network/Flow/Socket/Reflect 数据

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
     * __in        const WINDIVERT_ADDRESS *pAddr,
     * __out_opt   UINT *pSendLen);
     *
     * @param handle    WinDivert 句柄
     * @param pPacket   数据包
     * @param packetLen 数据包长度
     * @param pAddr     地址结构
     * @param pSendLen  发送的字节数（输出）
     * @return TRUE 成功，FALSE 失败
     */
    boolean WinDivertSend(Pointer handle, ByteBuffer pPacket, int packetLen, WINDIVERT_ADDRESS pAddr, int[] pSendLen);

    /**
     * 关闭 WinDivert 句柄
     *
     * @param handle WinDivert 句柄
     * @return TRUE 成功，FALSE 失败
     */
    boolean WinDivertClose(Pointer handle);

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
