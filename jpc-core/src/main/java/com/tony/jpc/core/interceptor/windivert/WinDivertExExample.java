package com.tony.jpc.core.interceptor.windivert;

import com.sun.jna.Pointer;

import java.nio.ByteBuffer;

/**
 * WinDivertEx 使用示例
 * <p>
 * 展示如何使用 WinDivertRecvEx 和 WinDivertSendEx 扩展接口
 */
public class WinDivertExExample {

    /**
     * 示例1：同步调用 WinDivertRecvEx（不使用异步 I/O）
     */
    public static void exampleSyncRecv() {
        WinDivertLibrary lib = WinDivertLibrary.INSTANCE;
        
        // 假设已经打开了 WinDivert 句柄
        Pointer handle = null; // WinDivertOpen(...)
        
        ByteBuffer packetBuffer = ByteBuffer.allocateDirect(65536);
        WinDivertLibrary.WINDIVERT_ADDRESS address = new WinDivertLibrary.WINDIVERT_ADDRESS();
        int[] recvLen = new int[1];
        
        // 同步调用：lpOverlapped = null, flags = 0
        boolean success = lib.WinDivertRecvEx(
            handle,
            packetBuffer,
            packetBuffer.capacity(),
            recvLen,
            WinDivertLibrary.WINDIVERT_FLAG_NONE,  // 默认标志
            address,
            null,   // pAddrLen 可为 null
            null    // lpOverlapped = null 表示同步调用
        );
        
        if (success && recvLen[0] > 0) {
            System.out.println("接收到 " + recvLen[0] + " 字节的数据包");
            // 处理数据包...
        }
    }

    /**
     * 示例2：同步调用 WinDivertSendEx（不使用异步 I/O）
     */
    public static void exampleSyncSend() {
        WinDivertLibrary lib = WinDivertLibrary.INSTANCE;
        
        // 假设已经打开了 WinDivert 句柄并准备了数据包
        Pointer handle = null;
        ByteBuffer packet = null;
        int packetLen = 0;
        WinDivertLibrary.WINDIVERT_ADDRESS address = null;
        
        int[] sendLen = new int[1];
        
        // 同步调用：lpOverlapped = null
        boolean success = lib.WinDivertSendEx(
            handle,
            packet,
            packetLen,
            sendLen,
            WinDivertLibrary.WINDIVERT_FLAG_NONE,  // 默认标志
            address,
            80,  // addrLen = WINDIVERT_ADDRESS 结构大小
            null // lpOverlapped = null 表示同步调用
        );
        
        if (success) {
            System.out.println("发送了 " + sendLen[0] + " 字节的数据包");
        }
    }

    /**
     * 示例3：使用嗅探模式（不阻断流量）
     */
    public static void exampleSniffMode() {
        WinDivertLibrary lib = WinDivertLibrary.INSTANCE;
        
        Pointer handle = null;
        ByteBuffer packetBuffer = ByteBuffer.allocateDirect(65536);
        WinDivertLibrary.WINDIVERT_ADDRESS address = new WinDivertLibrary.WINDIVERT_ADDRESS();
        int[] recvLen = new int[1];
        
        // 使用 SNIFF 标志，只观察不阻断
        boolean success = lib.WinDivertRecvEx(
            handle,
            packetBuffer,
            packetBuffer.capacity(),
            recvLen,
            WinDivertLibrary.WINDIVERT_FLAG_SNIFF,  // 嗅探模式
            address,
            null,
            null
        );
        
        if (success && recvLen[0] > 0) {
            System.out.println("嗅探到 " + recvLen[0] + " 字节的数据包（未阻断）");
            // 注意：嗅探模式下不需要调用 Send，数据包会继续正常传输
        }
    }

    /**
     * 示例4：丢弃特定数据包
     */
    public static void exampleDropPacket() {
        WinDivertLibrary lib = WinDivertLibrary.INSTANCE;
        
        Pointer handle = null;
        ByteBuffer packetBuffer = ByteBuffer.allocateDirect(65536);
        WinDivertLibrary.WINDIVERT_ADDRESS address = new WinDivertLibrary.WINDIVERT_ADDRESS();
        int[] recvLen = new int[1];
        
        boolean success = lib.WinDivertRecvEx(
            handle,
            packetBuffer,
            packetBuffer.capacity(),
            recvLen,
            WinDivertLibrary.WINDIVERT_FLAG_NONE,
            address,
            null,
            null
        );
        
        if (success && recvLen[0] > 0) {
            // 检查是否需要丢弃此数据包
            boolean shouldDrop = checkIfShouldDrop(packetBuffer, address);
            
            if (shouldDrop) {
                // 使用 DROP 标志重新接收并丢弃
                System.out.println("丢弃数据包");
                // 不再调用 Send，数据包即被丢弃
            } else {
                // 正常转发
                int[] sendLen = new int[1];
                lib.WinDivertSendEx(
                    handle,
                    packetBuffer,
                    recvLen[0],
                    sendLen,
                    WinDivertLibrary.WINDIVERT_FLAG_NONE,
                    address,
                    80,
                    null
                );
            }
        }
    }
    
    private static boolean checkIfShouldDrop(ByteBuffer packet, WinDivertLibrary.WINDIVERT_ADDRESS address) {
        // 实现丢弃逻辑
        return false;
    }

    /**
     * 示例5：批量接收（需要循环调用）
     */
    public static void exampleBatchRecv() {
        WinDivertLibrary lib = WinDivertLibrary.INSTANCE;
        
        Pointer handle = null;
        int batchSize = 100;
        
        for (int i = 0; i < batchSize; i++) {
            ByteBuffer packetBuffer = ByteBuffer.allocateDirect(65536);
            WinDivertLibrary.WINDIVERT_ADDRESS address = new WinDivertLibrary.WINDIVERT_ADDRESS();
            int[] recvLen = new int[1];
            
            boolean success = lib.WinDivertRecvEx(
                handle,
                packetBuffer,
                packetBuffer.capacity(),
                recvLen,
                WinDivertLibrary.WINDIVERT_FLAG_NONE,
                address,
                null,
                null
            );
            
            if (!success || recvLen[0] == 0) {
                break; // 没有更多数据包
            }
            
            // 处理数据包...
            processPacket(packetBuffer, recvLen[0], address);
        }
    }
    
    private static void processPacket(ByteBuffer packet, int length, WinDivertLibrary.WINDIVERT_ADDRESS address) {
        // 实现数据包处理逻辑
    }

    /**
     * 示例6：优雅关闭 WinDivert 句柄
     */
    public static void exampleGracefulShutdown() {
        WinDivertLibrary lib = WinDivertLibrary.INSTANCE;
        
        Pointer handle = null; // 假设已经打开了 WinDivert 句柄
        
        System.out.println("开始优雅关闭 WinDivert 句柄...");
        
        // 步骤1：关闭接收操作，停止接收新数据包
        boolean shutdownRecv = lib.WinDivertShutdown(handle, WinDivertLibrary.WINDIVERT_SHUTDOWN_RECV);
        if (shutdownRecv) {
            System.out.println("接收操作已关闭");
        }
        
        // 步骤2：处理完所有已接收的数据包
        // ... 处理剩余数据包 ...
        
        // 步骤3：关闭发送操作
        boolean shutdownSend = lib.WinDivertShutdown(handle, WinDivertLibrary.WINDIVERT_SHUTDOWN_SEND);
        if (shutdownSend) {
            System.out.println("发送操作已关闭");
        }
        
        // 步骤4：最后关闭句柄
        boolean closeSuccess = lib.WinDivertClose(handle);
        if (closeSuccess) {
            System.out.println("WinDivert 句柄已关闭");
        }
    }

    /**
     * 示例7：在拦截线程中使用 Shutdown
     */
    public static void exampleShutdownInThread() {
        WinDivertLibrary lib = WinDivertLibrary.INSTANCE;
        
        Pointer handle = null;
        Thread interceptThread = new Thread(() -> {
            ByteBuffer packetBuffer = ByteBuffer.allocateDirect(65536);
            WinDivertLibrary.WINDIVERT_ADDRESS address = new WinDivertLibrary.WINDIVERT_ADDRESS();
            int[] recvLen = new int[1];
            
            while (!Thread.currentThread().isInterrupted()) {
                boolean success = lib.WinDivertRecvEx(
                    handle,
                    packetBuffer,
                    packetBuffer.capacity(),
                    recvLen,
                    WinDivertLibrary.WINDIVERT_FLAG_NONE,
                    address,
                    null,
                    null
                );
                
                if (!success) {
                    // 检查是否是因为 Shutdown 导致的失败
                    break;
                }
                
                // 处理数据包...
                processPacket(packetBuffer, recvLen[0], address);
            }
            
            System.out.println("拦截线程退出");
        });
        
        interceptThread.start();
        
        // 在需要停止时
        try {
            Thread.sleep(10000); // 运行 10 秒
        } catch (InterruptedException e) {
            e.printStackTrace();
        }
        
        // 优雅关闭：先 Shutdown，再等待线程结束
        lib.WinDivertShutdown(handle, WinDivertLibrary.WINDIVERT_SHUTDOWN_BOTH);
        interceptThread.interrupt();
        
        try {
            interceptThread.join(5000); // 等待最多 5 秒
        } catch (InterruptedException e) {
            e.printStackTrace();
        }
        
        // 最后关闭句柄
        lib.WinDivertClose(handle);
        System.out.println("完全关闭");
    }

    /**
     * 主要优势说明：
     * 
     * WinDivertRecvEx/WinDivertSendEx 相比 Recv/Send 的优势：
     * 
     * 1. 支持异步 I/O（通过 lpOverlapped 参数）
     *    - 可以实现非阻塞操作
     *    - 适合高性能场景
     * 
     * 2. 支持更多标志位（flags 参数）
     *    - WINDIVERT_FLAG_SNIFF: 嗅探模式
     *    - WINDIVERT_FLAG_DROP: 丢弃模式
     *    - WINDIVERT_FLAG_DEFRAGMENT: 自动分片重组
     * 
     * 3. 更灵活的地址结构处理（pAddrLen 参数）
     *    - 可以处理不同版本的地址结构
     * 
     * 4. 更好的性能
     *    - 减少系统调用开销
     *    - 支持批量操作
     * 
     * WinDivertShutdown 的作用：
     * 
     * 1. 优雅关闭：避免直接 Close 导致的阻塞
     * 2. 分别控制：可以单独关闭接收或发送
     * 3. 线程安全：使得阻塞的 Recv/Send 调用能够返回
     * 4. 推荐用法：Shutdown → 等待操作完成 → Close
     */
}
