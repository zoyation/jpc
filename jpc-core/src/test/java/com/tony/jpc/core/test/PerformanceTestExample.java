package com.tony.jpc.core.test;

import com.tony.jpc.common.model.ProxyRule;
import com.tony.jpc.common.model.ProxyServerConfig;
import com.tony.jpc.core.interceptor.WindowsWinDivertInterceptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * WinDivert 性能测试示例
 * <p>
 * 此测试用于验证性能优化效果
 */
public class PerformanceTestExample {
    
    private static final Logger logger = LoggerFactory.getLogger(PerformanceTestExample.class);
    
    /**
     * 性能测试主方法
     */
    public static void main(String[] args) {
        logger.info("=== WinDivert 性能测试开始 ===");
        
        // 1. 准备测试数据
        List<ProxyRule> rules = createTestRules();
        List<ProxyServerConfig> proxyServers = createTestProxyServers();
        
        // 2. 创建拦截器
        WindowsWinDivertInterceptor interceptor = new WindowsWinDivertInterceptor(rules, proxyServers);
        
        // 3. 启动拦截器
        logger.info("启动拦截器...");
        interceptor.start();
        
        // 4. 运行一段时间进行测试
        try {
            logger.info("拦截器已启动，正在进行性能测试...");
            logger.info("请打开浏览器访问网站，观察日志中的性能指标");
            logger.info("测试将持续 60 秒...");
            
            Thread.sleep(60000); // 测试 60 秒
            
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            // 5. 停止拦截器
            logger.info("停止拦截器...");
            interceptor.stop();
            logger.info("=== 性能测试结束 ===");
        }
    }
    
    /**
     * 创建测试规则
     */
    private static List<ProxyRule> createTestRules() {
        List<ProxyRule> rules = new ArrayList<>();
        
        // 添加一些测试规则
        ProxyRule rule1 = new ProxyRule();
        rule1.setAppName("chrome.exe");
        rule1.setProtocol("SOCKS5");
        rule1.setProxyServerId("127.0.0.1:1080");
        rule1.setEnabled(true);
        rules.add(rule1);
        
        ProxyRule rule2 = new ProxyRule();
        rule2.setAppName("firefox.exe");
        rule2.setProtocol("DIRECT");
        rule2.setEnabled(true);
        rules.add(rule2);
        
        return rules;
    }
    
    /**
     * 创建测试代理服务器配置
     */
    private static List<ProxyServerConfig> createTestProxyServers() {
        List<ProxyServerConfig> servers = new ArrayList<>();
        
        ProxyServerConfig server = new ProxyServerConfig();
        server.setHost("127.0.0.1");
        server.setPort(1080);
        server.setProtocol("SOCKS5");
        server.setEnabled(true);
        servers.add(server);
        
        return servers;
    }
}
