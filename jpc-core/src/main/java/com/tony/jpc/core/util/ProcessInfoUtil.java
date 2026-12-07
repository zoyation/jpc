package com.tony.jpc.core.util;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.Memory;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.Psapi;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.ptr.IntByReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * Windows 进程信息工具类
 * 用于获取端口与进程ID的映射关系
 */
public class ProcessInfoUtil {
    
    private static final Logger logger = LoggerFactory.getLogger(ProcessInfoUtil.class);

    /** Win32 错误码：ERROR_INSUFFICIENT_BUFFER（缓冲区不足） */
    private static final int ERROR_INSUFFICIENT_BUFFER = 122;
    
    /**
     * TCP 表条目结构 (MIB_TCPROW_OWNER_PID)
     * 大小: 24 bytes
     */
    public static class MibTcpRowOwnerPid extends Structure {
        public int state;           // 4 bytes - 连接状态
        public int localAddr;       // 4 bytes - 本地地址（网络字节序）
        public byte[] localPort = new byte[4];  // 4 bytes - 本地端口（网络字节序，只使用前2个字节）
        public int remoteAddr;      // 4 bytes - 远程地址（网络字节序）
        public byte[] remotePort = new byte[4]; // 4 bytes - 远程端口（网络字节序，只使用前2个字节）
        public int owningPid;       // 4 bytes - 进程ID
        
        @Override
        protected List<String> getFieldOrder() {
            return Arrays.asList("state", "localAddr", "localPort", "remoteAddr", "remotePort", "owningPid");
        }
    }
    
    /**
     * 端口到进程ID的映射信息
     */
    public static class PortProcessInfo {
        public int localPort;
        public String remoteAddress;
        public int remotePort;
        public int processId;
        
        public PortProcessInfo(int localPort, String remoteAddress, int remotePort, int processId) {
            this.localPort = localPort;
            this.remoteAddress = remoteAddress;
            this.remotePort = remotePort;
            this.processId = processId;
        }
        
        /**
         * 生成缓存键
         */
        public String getKey() {
            return localPort + "_" + remoteAddress + "_" + remotePort;
        }
    }
    
    /**
     * Iphlpapi 扩展接口
     */
    public interface IphlpapiExt extends com.sun.jna.win32.StdCallLibrary {
        IphlpapiExt INSTANCE = Native.load("iphlpapi", IphlpapiExt.class);
        
        /**
         * GetExtendedTcpTable 函数
         * 
         * @param pTcpTable TCP 表缓冲区
         * @param pdwSize 缓冲区大小
         * @param bOrder 是否排序
         * @param ulAf 地址族
         * @param tcpTableClass 表类型
         * @param reserved 保留参数
         * @return 错误代码，0 表示成功
         */
        int GetExtendedTcpTable(Pointer pTcpTable, int[] pdwSize, boolean bOrder, 
                                int ulAf, int tcpTableClass, int reserved);
    }
    
    /**
     * 获取所有 TCP 连接的端口-进程映射
     * 
     * @return 端口-进程映射列表
     */
    public static List<PortProcessInfo> getTcpPortProcessMap() {
        List<PortProcessInfo> result = new ArrayList<>();
        
        try {
            // 调用 GetExtendedTcpTable 获取 TCP 连接表
            // 参数说明：
            // - pTcpTable: 输出缓冲区
            // - pdwSize: 缓冲区大小
            // - bOrder: 是否排序
            // - ulAf: 地址族 (AF_INET = 2)
            // - tcpTableClass: 表类型 (TCP_TABLE_OWNER_PID_CONNECTIONS = 4)
            // - reserved: 保留参数，必须为0
            
            int AF_INET = 2;
            int TCP_TABLE_OWNER_PID_CONNECTIONS = 4;
            
            // 第一次调用，获取所需缓冲区大小
            int[] size = new int[1];
            int ret = IphlpapiExt.INSTANCE.GetExtendedTcpTable(
                    null, size, true, AF_INET, TCP_TABLE_OWNER_PID_CONNECTIONS, 0);
            
            if (ret != ERROR_INSUFFICIENT_BUFFER) {
                logger.warn("GetExtendedTcpTable 第一次调用失败，错误代码: {}", ret);
                return result;
            }
            
            // 分配缓冲区并再次调用
            Pointer buffer = new Memory(size[0]);
            ret = IphlpapiExt.INSTANCE.GetExtendedTcpTable(
                    buffer, size, true, AF_INET, TCP_TABLE_OWNER_PID_CONNECTIONS, 0);
            
            if (ret != 0) {
                logger.warn("GetExtendedTcpTable 第二次调用失败，错误代码: {}", ret);
                return result;
            }
            
            // 解析 TCP 表
            // 前4个字节是条目数量
            int numEntries = buffer.getInt(0);
            logger.debug("TCP 连接表条目数: {}", numEntries);
            
            // 每个条目大小为 24 字节
            int rowSize = 24;
            
            for (int i = 0; i < numEntries; i++) {
                // 计算每个条目的偏移量
                int offset = 4 + (i * rowSize);
                
                // 读取字段
                int state = buffer.getInt(offset);
                int localAddr = buffer.getInt(offset + 4);
                
                // 读取端口（网络字节序，需要转换）
                byte portByte1 = buffer.getByte(offset + 8);
                byte portByte2 = buffer.getByte(offset + 9);
                int localPort = ((portByte1 & 0xFF) << 8) | (portByte2 & 0xFF);
                
                int remoteAddr = buffer.getInt(offset + 12);
                
                byte remotePortByte1 = buffer.getByte(offset + 16);
                byte remotePortByte2 = buffer.getByte(offset + 17);
                int remotePort = ((remotePortByte1 & 0xFF) << 8) | (remotePortByte2 & 0xFF);
                
                int owningPid = buffer.getInt(offset + 20);
                
                // 转换 IP 地址（网络字节序）
                String remoteAddress = convertIpAddress(remoteAddr);
                
                // 添加出站连接：SYN_SENT(3) 及之后的状态（含已建立、关闭中、TIME_WAIT 等），
                // 这样新连接在 SYN 阶段就能查到进程ID，无需再依赖 netstat 兜底
                if (state >= 3) {
                    PortProcessInfo info = new PortProcessInfo(
                            localPort, remoteAddress, remotePort, owningPid);
                    result.add(info);
                }
            }
            
            logger.debug("获取到 {} 条已建立的 TCP 连接记录", result.size());
            
        } catch (Exception e) {
            logger.error("获取 TCP 端口-进程映射失败", e);
        }
        
        return result;
    }
    
    /**
     * 将整数形式的 IP 地址转换为字符串形式
     * 注意：IP 地址是网络字节序（大端序）
     */
    private static String convertIpAddress(int ipInt) {
        return String.format("%d.%d.%d.%d",
                (ipInt) & 0xFF,
                (ipInt >> 8) & 0xFF,
                (ipInt >> 16) & 0xFF,
                (ipInt >> 24) & 0xFF);
    }
    
    /**
     * 通过 netstat 命令获取指定端口的进程ID
     * 
     * @param localPort 本地端口
     * @return 进程ID，未找到返回 0
     */
    public static int getProcessIdByNetstat(int localPort) {
        try {
            // 执行命令: netstat -ano | findstr :<port>
            String command = "cmd.exe /c netstat -ano | findstr :" + localPort;
            
            Process process = Runtime.getRuntime().exec(command);
            
            // 读取输出
            java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(process.getInputStream()));
            
            String line;
            while ((line = reader.readLine()) != null) {
                // 示例输出: TCP    0.0.0.0:8080    0.0.0.0:0    LISTENING    12345
                // 或: TCP    192.168.1.100:54321    93.184.216.34:80    ESTABLISHED    12345
                
                if (line.contains(":" + localPort + " ") || line.contains(":" + localPort + "\t")) {
                    // 提取最后一列（PID）
                    String[] parts = line.trim().split("\\s+");
                    if (parts.length > 0) {
                        try {
                            int pid = Integer.parseInt(parts[parts.length - 1]);
                            logger.debug("通过 netstat 查找到端口 {} 的进程ID: {}", localPort, pid);
                            return pid;
                        } catch (NumberFormatException e) {
                            logger.warn("解析 PID 失败: {}", parts[parts.length - 1]);
                        }
                    }
                }
            }
            
            reader.close();
            process.waitFor();
            
        } catch (Exception e) {
            logger.warn("通过 netstat 获取进程ID失败", e);
        }
        
        return 0;
    }
    
    /**
     * 通过 tasklist 命令获取指定进程名的进程ID
     * 
     * @param processName 进程名称（如 chrome.exe）
     * @return 进程ID列表
     */
    public static List<Integer> getProcessIdsByName(String processName) {
        List<Integer> pids = new ArrayList<>();

        if (processName == null || processName.trim().isEmpty()) {
            return pids;
        }
        // 进程名会拼进 tasklist 命令，禁止可能破坏命令行的字符
        if (!processName.matches("[^\\p{Cntrl}\"&|;<>^%`]+")) {
            logger.warn("拒绝执行不安全的进程名查询: {}", processName);
            return pids;
        }

        try {
            // 执行命令: tasklist /FI "IMAGENAME eq <name>" /FO CSV /NH
            String command = "cmd.exe /c tasklist /FI \"IMAGENAME eq " + processName + "\" /FO CSV /NH";
            
            Process process = Runtime.getRuntime().exec(command);
            
            // 读取输出
            java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(process.getInputStream()));
            
            String line;
            while ((line = reader.readLine()) != null) {
                // 示例输出: "chrome.exe","12345","Console","1","50,000 K"
                if (line.contains(processName)) {
                    String[] parts = line.split(",");
                    if (parts.length >= 2) {
                        try {
                            // 移除引号并解析 PID
                            String pidStr = parts[1].replace("\"", "").trim();
                            int pid = Integer.parseInt(pidStr);
                            pids.add(pid);
                        } catch (NumberFormatException e) {
                            logger.warn("解析 PID 失败: {}", parts[1]);
                        }
                    }
                }
            }
            
            reader.close();
            process.waitFor();
            
            logger.debug("通过 tasklist 查找到进程 {} 的 {} 个实例", processName, pids.size());
            
        } catch (Exception e) {
            logger.warn("通过 tasklist 获取进程ID失败", e);
        }
        
        return pids;
    }
    
    /**
     * 按进程名查找正在运行的进程的完整路径（去重，保持枚举顺序）。
     * <p>
     * 直接枚举进程并读取镜像路径，不经过 tasklist/wmic，进程名不会被拼进命令行。
     * 路径取法与拦截器识别进程时一致（GetModuleFileNameExW），因此结果可直接用于规则的应用路径匹配。
     *
     * @param processName 进程名（如 chrome.exe），按文件名忽略大小写比较
     * @return 进程完整路径列表；没有运行中的同名进程时为空列表
     */
    public static List<String> getProcessPathsByName(String processName) {
        List<String> paths = new ArrayList<>();
        if (processName == null || processName.trim().isEmpty()) {
            return paths;
        }
        String targetName = processName.trim();

        try {
            int[] pids = new int[1024];
            IntByReference bytesReturned = new IntByReference();
            // 返回的长度等于缓冲区大小说明进程太多放不下，扩大后重试
            while (!Psapi.INSTANCE.EnumProcesses(pids, pids.length * 4, bytesReturned)
                    || bytesReturned.getValue() == pids.length * 4) {
                if (bytesReturned.getValue() < pids.length * 4) {
                    return paths;   // 调用失败
                }
                pids = new int[pids.length * 2];
            }

            int count = bytesReturned.getValue() / 4;
            for (int i = 0; i < count; i++) {
                String path = getProcessImagePath(pids[i]);
                if (path == null) {
                    continue;
                }
                int lastSlash = Math.max(path.lastIndexOf('\\'), path.lastIndexOf('/'));
                String fileName = path.substring(lastSlash + 1);
                if (fileName.equalsIgnoreCase(targetName) && !paths.contains(path)) {
                    paths.add(path);
                }
            }
        } catch (Exception e) {
            logger.warn("按进程名 {} 查找进程路径失败", processName, e);
        }

        return paths;
    }

    /**
     * 读取指定进程的可执行文件完整路径。
     *
     * @return 完整路径；进程已退出、无权限读取或失败时返回 null
     */
    public static String getProcessImagePath(int processId) {
        if (processId <= 0) {
            return null;
        }
        WinNT.HANDLE process = Kernel32.INSTANCE.OpenProcess(
                WinNT.PROCESS_QUERY_LIMITED_INFORMATION, false, processId);
        if (process == null || WinNT.INVALID_HANDLE_VALUE.equals(process)) {
            return null;
        }
        try {
            char[] pathBuffer = new char[2048];
            int pathLength = Psapi.INSTANCE.GetModuleFileNameExW(process, null, pathBuffer, pathBuffer.length);
            return pathLength > 0 ? new String(pathBuffer, 0, pathLength) : null;
        } finally {
            Kernel32.INSTANCE.CloseHandle(process);
        }
    }

    /**
     * 通过 wmic 命令获取进程的详细信息
     * 
     * @param processId 进程ID
     * @return 进程信息 Map（包含 Name, ExecutablePath, CommandLine 等）
     */
    public static Map<String, String> getProcessInfoByWmic(int processId) {
        Map<String, String> info = new HashMap<>();
        
        try {
            // 执行命令: wmic process where ProcessId=<pid> get Name,ExecutablePath,CommandLine /format:list
            String command = "cmd.exe /c wmic process where ProcessId=" + processId + 
                           " get Name,ExecutablePath,CommandLine /format:list";
            
            Process process = Runtime.getRuntime().exec(command);
            
            // 读取输出
            java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(process.getInputStream()));
            
            String line;
            while ((line = reader.readLine()) != null) {
                // 示例输出:
                // CommandLine=C:\Program Files\Chrome\chrome.exe --flag-switches-begin
                // ExecutablePath=C:\Program Files\Chrome\chrome.exe
                // Name=chrome.exe
                
                if (line.contains("=")) {
                    String[] parts = line.split("=", 2);
                    if (parts.length == 2) {
                        info.put(parts[0].trim(), parts[1].trim());
                    }
                }
            }
            
            reader.close();
            process.waitFor();
            
        } catch (Exception e) {
            logger.warn("通过 wmic 获取进程信息失败", e);
        }
        
        return info;
    }
}
