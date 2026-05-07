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
 * macOS PF (Packet Filter) 网络拦截器
 * 
 * 使用 pfctl/Packet Filter 拦截系统网络请求
 * 需要 root 权限运行
 */
public class MacPFInterceptor implements NetworkInterceptor {

    private static final Logger logger = LoggerFactory.getLogger(MacPFInterceptor.class);
    
    /** 代理规则列表 */
    private final List<ProxyRule> rules;
    
    /** 代理服务器配置列表 */
    private final List<ProxyServerConfig> proxyServers;
    
    /** 是否正在运行 */
    private volatile boolean running = false;
    
    /** PF 配置文件路径 */
    private final String pfConfigPath = "/etc/pf.conf";
    
    public MacPFInterceptor(List<ProxyRule> rules, List<ProxyServerConfig> proxyServers) {
        this.rules = rules;
        this.proxyServers = proxyServers;
    }
    
    @Override
    public void start() {
        if (running) {
            logger.warn("PF 拦截器已经在运行");
            return;
        }
        
        try {
            // 检查是否有 root 权限
            checkRootPermission();
            
            // 启用 PF
            enablePF();
            
            // 设置 PF 规则
            setupPFRules();
            
            running = true;
            logger.info("macOS PF 拦截器已启动");
            
        } catch (Exception e) {
            logger.error("启动 PF 拦截器失败", e);
            throw new RuntimeException("启动 PF 拦截器失败", e);
        }
    }
    
    @Override
    public void stop() {
        if (!running) {
            return;
        }
        
        try {
            // 清除 PF 规则
            clearPFRules();
            
            running = false;
            logger.info("macOS PF 拦截器已停止");
            
        } catch (Exception e) {
            logger.error("停止 PF 拦截器失败", e);
        }
    }
    
    @Override
    public boolean isRunning() {
        return running;
    }
    
    @Override
    public String getType() {
        return "macOS PF";
    }
    
    @Override
    public String getSupportedOS() {
        return "mac";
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
                throw new SecurityException("需要 root 权限才能配置 PF");
            }
        }
    }
    
    /**
     * 启用 PF
     */
    private void enablePF() throws IOException {
        logger.debug("启用 PF...");
        
        // 加载 PF 内核模块
        executeCommand("kextload /System/Library/Extensions/pf.kext");
        
        // 启动 PF
        executeCommand("pfctl -e");
        
        logger.info("PF 已启用");
    }
    
    /**
     * 设置 PF 规则
     */
    private void setupPFRules() throws IOException {
        logger.debug("设置 PF 规则...");
        
        // 备份原有配置
        executeCommand("cp /etc/pf.conf /etc/pf.conf.backup");
        
        // 构建 PF 规则
        StringBuilder pfRules = new StringBuilder();
        pfRules.append("# JPC Proxy Rules\n");
        pfRules.append("set skip on lo0\n");
        
        // 获取第一个可用的代理服务器作为默认代理
        ProxyServerConfig defaultProxy = findDefaultProxy();
        
        if (defaultProxy != null) {
            // 添加重定向规则到代理服务器
            String proxyHost = defaultProxy.getHost();
            int proxyPort = defaultProxy.getPort();
            
            logger.info("使用代理服务器：{}:{} ({})", proxyHost, proxyPort, defaultProxy.getProtocol());
            
            // 为每个应用规则添加 PF 规则
            for (ProxyRule rule : rules) {
                if (!rule.getEnabled()) {
                    continue;
                }
                
                String appName = rule.getAppName();
                if (appName != null && !appName.isEmpty()) {
                    // 根据应用路径添加锚定规则
                    String appPath = rule.getAppPath();
                    if (appPath != null && !appPath.isEmpty()) {
                        // 注意：macOS PF 的 route-to 语法需要根据实际情况调整
                        // 这里只是示例，实际实现可能需要更复杂的配置
                        pfRules.append("anchor \"jpc/" + appName + "\"\n");
                        pfRules.append("pass out proto tcp from any to any anchor \"jpc/" + appName + "\"\n");
                    }
                }
            }
            
            // 添加全局重定向规则（如果需要）
            // 注意：这会将所有流量重定向到代理，需要根据实际需求调整
            // pfRules.append("rdr pass inet proto tcp from any to any -> ")
            //        .append(proxyHost)
            //        .append(" port ")
            //        .append(proxyPort)
            //        .append("\n");
        } else {
            logger.warn("未找到可用的代理服务器配置");
        }
        
        // 写入临时配置文件
        String tempConfig = "/tmp/pf_jpc.conf";
        java.nio.file.Files.write(
            java.nio.file.Paths.get(tempConfig),
            pfRules.toString().getBytes()
        );
        
        // 加载新配置
        executeCommand("pfctl -f " + tempConfig);
        
        logger.info("PF 规则设置完成");
    }
    
    /**
     * 查找默认代理服务器
     */
    private ProxyServerConfig findDefaultProxy() {
        if (proxyServers == null || proxyServers.isEmpty()) {
            return null;
        }
        
        // 返回第一个启用的有效代理服务器
        for (ProxyServerConfig server : proxyServers) {
            if (server.getEnabled() && server.isValid()) {
                return server;
            }
        }
        
        return null;
    }
    
    /**
     * 清除 PF 规则
     */
    private void clearPFRules() throws IOException {
        logger.debug("清除 PF 规则...");
        
        // 恢复备份配置
        executeCommand("pfctl -f /etc/pf.conf.backup");
        
        // 删除临时文件
        new java.io.File("/tmp/pf_jpc.conf").delete();
        
        logger.info("PF 规则已清除");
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
