package com.tony.jpc.core.test;

import com.tony.jpc.core.util.ProcessInfoUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * 进程信息工具测试类
 */
public class ProcessInfoTest {
    
    private static final Logger logger = LoggerFactory.getLogger(ProcessInfoTest.class);
    
    public static void main(String[] args) {
        logger.info("开始测试进程信息获取功能...");
        
        try {
            // 获取 TCP 端口-进程映射
            List<ProcessInfoUtil.PortProcessInfo> connections = 
                ProcessInfoUtil.getTcpPortProcessMap();
            
            logger.info("获取到 {} 条 TCP 连接记录", connections.size());
            
            // 打印前10条记录作为示例
            int count = 0;
            for (ProcessInfoUtil.PortProcessInfo conn : connections) {
                if (count++ >= 10) break;
                
                logger.info("本地端口: {}, 远程地址: {}, 远程端口: {}, 进程ID: {}", 
                    conn.localPort, conn.remoteAddress, conn.remotePort, conn.processId);
            }
            
            logger.info("测试完成");
            
        } catch (Exception e) {
            logger.error("测试失败", e);
        }
    }
}
