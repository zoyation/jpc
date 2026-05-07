package com.tony.jpc.core.interceptor;

import com.tony.jpc.common.constant.JpcConstants;
import com.tony.jpc.common.model.ProxyRule;
import com.tony.jpc.common.model.ProxyServerConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.List;

/**
 * Linux Netfilter/iptables 网络拦截器
 * 
 * 使用 iptables/netfilter 拦截系统网络请求
 * 需要 root 权限运行
 */
public class LinuxNetfilterInterceptor implements NetworkInterceptor {

    private static final Logger logger = LoggerFactory.getLogger(LinuxNetfilterInterceptor.class);
    
    /** 代理规则列表 */
    private final List<ProxyRule> rules;
    
    /** 代理服务器配置列表 */
    private final List<ProxyServerConfig> proxyServers;
    
    /** 是否正在运行 */
    private volatile boolean running = false;
    
    public LinuxNetfilterInterceptor(List<ProxyRule> rules, List<ProxyServerConfig> proxyServers) {
        this.rules = rules;
        this.proxyServers = proxyServers;
    }
    
    @Override
    public void start() {
        if (running) {
            logger.warn("Netfilter 拦截器已经在运行");
            return;
        }
        
        try {
            // 检查是否有 root 权限
            checkRootPermission();
            
            // 启用 IP 转发
            enableIPForwarding();
            
            // 设置 iptables 规则
            setupIptablesRules();
            
            running = true;
            logger.info("Linux Netfilter 拦截器已启动");
            
        } catch (Exception e) {
            logger.error("启动 Netfilter 拦截器失败", e);
            throw new RuntimeException("启动 Netfilter 拦截器失败", e);
        }
    }
    
    @Override
    public void stop() {
        if (!running) {
            return;
        }
        
        try {
            // 清除 iptables 规则
            clearIptablesRules();
            
            running = false;
            logger.info("Linux Netfilter 拦截器已停止");
            
        } catch (Exception e) {
            logger.error("停止 Netfilter 拦截器失败", e);
        }
    }
    
    @Override
    public boolean isRunning() {
        return running;
    }
    
    @Override
    public String getType() {
        return "Linux Netfilter";
    }
    
    @Override
    public String getSupportedOS() {
        return "linux";
    }
    
    /**
     * 检查 root 权限
     */
    private void checkRootPermission() throws IOException {
        ProcessBuilder pb = new ProcessBuilder("id", "-u");
        Process process = pb.start();
        
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream()))) {
            String uid = reader.readLine();
            if (!"0".equals(uid)) {
                throw new SecurityException("需要 root 权限才能配置 netfilter");
            }
        }
    }
    
    /**
     * 启用 IP 转发
     */
    private void enableIPForwarding() throws IOException {
        logger.debug("启用 IP 转发...");
        
        Runtime.getRuntime().exec(
            new String[]{"sysctl", "-w", "net.ipv4.ip_forward=1"}
        );
        
        logger.info("IP 转发已启用");
    }
    
    /**
     * 设置 iptables 规则
     */
    private void setupIptablesRules() throws IOException {
        logger.debug("设置 iptables 规则...");
        
        // 清除旧规则
        executeCommand("iptables -F OUTPUT");
        
        // 为每个应用规则添加 iptables 规则
        for (ProxyRule rule : rules) {
            if (!rule.getEnabled()) {
                continue;
            }
            
            String appName = rule.getAppName();
            if (appName != null && !appName.isEmpty()) {
                // 根据应用名称设置规则
                // 使用 owner match 模块
                // 注意：这里需要根据实际代理配置来设置目标地址
                // 对于 SOCKS/HTTP 代理，需要建立 NAT 规则或使用 REDIRECT 到本地处理程序
                
                // 示例：重定向所有 HTTP 流量（端口 80）
                String cmd = String.format(
                    "iptables -A OUTPUT -m owner --uid-owner %s -p tcp --dport 80 -j REDIRECT --to-port %d",
                    appName, 8888
                );
                executeCommand(cmd);
                
                // 示例：重定向所有 HTTPS 流量（端口 443）
                cmd = String.format(
                    "iptables -A OUTPUT -m owner --uid-owner %s -p tcp --dport 443 -j REDIRECT --to-port %d",
                    appName, 8888
                );
                executeCommand(cmd);
                
                logger.debug("添加 iptables 规则：{} -> 重定向到本地处理", appName);
            }
        }
        
        logger.info("iptables 规则设置完成");
    }
    
    /**
     * 清除 iptables 规则
     */
    private void clearIptablesRules() throws IOException {
        logger.debug("清除 iptables 规则...");
        
        // 清除 OUTPUT 链的所有规则
        executeCommand("iptables -F OUTPUT");
        
        logger.info("iptables 规则已清除");
    }
    
    /**
     * 执行 shell 命令
     */
    private void executeCommand(String command) throws IOException {
        logger.debug("执行命令：{}", command);
        
        ProcessBuilder pb = new ProcessBuilder("sh", "-c", command);
        Process process = pb.start();
        
        try {
            int exitCode = process.waitFor();
            if (exitCode != 0) {
                String error = new String(process.getErrorStream().readAllBytes());
                logger.error("命令执行失败：{}, 错误：{}", command, error);
                throw new IOException("命令执行失败：" + command);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("命令执行被中断", e);
        }
    }
}
