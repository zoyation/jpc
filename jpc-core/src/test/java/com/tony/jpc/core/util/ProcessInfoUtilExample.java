package com.tony.jpc.core.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;

/**
 * ProcessInfoUtil 使用示例
 */
public class ProcessInfoUtilExample {
    
    private static final Logger logger = LoggerFactory.getLogger(ProcessInfoUtilExample.class);
    
    public static void main(String[] args) {
        // 示例1: 通过端口获取进程ID（使用 netstat 命令）
        example1_GetProcessIdByPort();
        
        // 示例2: 通过进程名获取进程ID列表
        example2_GetProcessIdsByName();
        
        // 示例3: 获取进程详细信息
        example3_GetProcessDetails();
        
        // 示例4: 对比不同方法的性能
        example4_CompareMethods();
    }
    
    /**
     * 示例1: 通过端口获取进程ID
     */
    private static void example1_GetProcessIdByPort() {
        System.out.println("===== 示例1: 通过端口获取进程ID =====");
        
        int port = 8080; // 替换为您要查询的端口
        int pid = ProcessInfoUtil.getProcessIdByNetstat(port);
        
        if (pid > 0) {
            System.out.println("端口 " + port + " 对应的进程ID: " + pid);
            
            // 获取进程详细信息
            Map<String, String> info = ProcessInfoUtil.getProcessInfoByWmic(pid);
            System.out.println("进程名称: " + info.get("Name"));
            System.out.println("进程路径: " + info.get("ExecutablePath"));
            System.out.println("命令行: " + info.get("CommandLine"));
        } else {
            System.out.println("未找到端口 " + port + " 对应的进程");
        }
        System.out.println();
    }
    
    /**
     * 示例2: 通过进程名获取进程ID
     */
    private static void example2_GetProcessIdsByName() {
        System.out.println("===== 示例2: 通过进程名获取进程ID =====");
        
        String processName = "chrome.exe"; // 替换为您要查询的进程名
        List<Integer> pids = ProcessInfoUtil.getProcessIdsByName(processName);
        
        if (!pids.isEmpty()) {
            System.out.println("找到 " + pids.size() + " 个 " + processName + " 进程:");
            for (int i = 0; i < pids.size(); i++) {
                System.out.println("  [" + (i + 1) + "] PID: " + pids.get(i));
            }
        } else {
            System.out.println("未找到进程: " + processName);
        }
        System.out.println();
    }
    
    /**
     * 示例3: 获取进程详细信息
     */
    private static void example3_GetProcessDetails() {
        System.out.println("===== 示例3: 获取进程详细信息 =====");
        
        int pid = 12345; // 替换为实际的进程ID
        
        Map<String, String> info = ProcessInfoUtil.getProcessInfoByWmic(pid);
        
        if (!info.isEmpty()) {
            System.out.println("进程ID: " + pid);
            System.out.println("名称: " + info.get("Name"));
            System.out.println("路径: " + info.get("ExecutablePath"));
            System.out.println("命令行: " + info.get("CommandLine"));
        } else {
            System.out.println("未找到进程ID: " + pid);
        }
        System.out.println();
    }
    
    /**
     * 示例4: 对比不同方法的性能
     */
    private static void example4_CompareMethods() {
        System.out.println("===== 示例4: 性能对比 =====");
        
        int port = 8080;
        int iterations = 10;
        
        // 方法1: 使用 JNA 调用 Windows API（当前默认方法）
        long start1 = System.currentTimeMillis();
        for (int i = 0; i < iterations; i++) {
            ProcessInfoUtil.getTcpPortProcessMap();
        }
        long time1 = System.currentTimeMillis() - start1;
        System.out.println("JNA API 方法: " + time1 + "ms (平均 " + (time1 / iterations) + "ms/次)");
        
        // 方法2: 使用 netstat 命令
        long start2 = System.currentTimeMillis();
        for (int i = 0; i < iterations; i++) {
            ProcessInfoUtil.getProcessIdByNetstat(port);
        }
        long time2 = System.currentTimeMillis() - start2;
        System.out.println("netstat 命令: " + time2 + "ms (平均 " + (time2 / iterations) + "ms/次)");
        
        System.out.println();
        System.out.println("结论:");
        System.out.println("- JNA API 方法更快，但需要一次性获取所有连接");
        System.out.println("- netstat 命令更慢，但可以直接查询特定端口");
        System.out.println("- 建议: 高频场景使用 JNA API + 缓存，低频场景可使用 netstat");
    }
}
