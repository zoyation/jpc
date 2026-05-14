package com.tony.jpc.core.interceptor;

import com.tony.jpc.common.model.ProxyRule;
import com.tony.jpc.common.model.ProxyServerConfig;
import com.tony.jpc.common.model.TrafficStats;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 网络拦截器管理器 - 管理所有网络拦截和流量转发
 */
public class NetworkInterceptorManager {

    private static final Logger logger = LoggerFactory.getLogger(NetworkInterceptorManager.class);
    
    /** 当前操作系统的拦截器 */
    private NetworkInterceptor activeInterceptor;
    
    /** 规则匹配引擎 */
    private RuleMatcher ruleMatcher;
    
    /** 代理服务器配置 Map（按 ID 索引） */
    private Map<String, ProxyServerConfig> proxyServerMap = new ConcurrentHashMap<>();
    
    /** 流量统计 */
    private Map<String, TrafficStats> trafficStats = new ConcurrentHashMap<>();
    
    /** 是否已启动 */
    private boolean started = false;
    
    public NetworkInterceptorManager() {
        this.ruleMatcher = new RuleMatcher();
    }
    
    /**
     * 初始化并启动拦截器
     * @param rules 代理规则列表
     * @param proxyServers 代理服务器配置列表
     */
    public void start(List<ProxyRule> rules, List<ProxyServerConfig> proxyServers) {
        if (started) {
            logger.warn("拦截器已经启动");
            return;
        }
        
        try {
            // 构建代理服务器索引
            if (proxyServers != null) {
                for (ProxyServerConfig server : proxyServers) {
                    if (server.getEnabled() && server.isValid()) {
                        String id = server.getHost() + ":" + server.getPort();
                        proxyServerMap.put(id, server);
                    }
                }
            }
            
            // 根据操作系统类型创建对应的拦截器
            String osType = System.getProperty("os.name").toLowerCase();
            
            if (osType.contains("win")) {
                logger.info("检测到 Windows 系统，使用 WinDivert 拦截器");
                activeInterceptor = new WindowsWinDivertInterceptor(rules, proxyServers);
            } else if (osType.contains("linux")) {
                logger.info("检测到 Linux 系统，使用 Netfilter 拦截器");
                activeInterceptor = new LinuxNetfilterInterceptor(rules, proxyServers);
            } else if (osType.contains("mac")) {
                logger.info("检测到 macOS 系统，使用 PF 拦截器");
                activeInterceptor = new MacPFInterceptor(rules, proxyServers);
            } else {
                throw new UnsupportedOperationException("不支持的操作系统：" + osType);
            }
            
            // 更新规则匹配器
            ruleMatcher.updateRules(rules);
            
            // 启动拦截器
            activeInterceptor.start();
            started = true;
            
            logger.info("网络拦截器已启动：{}", activeInterceptor.getType());
            logger.info("已加载 {} 个代理服务器配置", proxyServerMap.size());
            
        } catch (Exception e) {
            logger.error("启动网络拦截器失败", e);
            throw new RuntimeException("启动网络拦截器失败", e);
        }
    }
    
    /**
     * 停止拦截器
     */
    public void stop() {
        if (!started) {
            return;
        }
        
        try {
            if (activeInterceptor != null) {
                activeInterceptor.stop();
            }
            started = false;
            logger.info("网络拦截器已停止");
        } catch (Exception e) {
            logger.error("停止网络拦截器失败", e);
        }
    }
    
    /**
     * 更新代理规则
     */
    public void updateRules(List<ProxyRule> rules) {
        if (ruleMatcher != null) {
            ruleMatcher.updateRules(rules);
            
            // 如果使用的是 Windows WinDivert 拦截器，清空其规则匹配缓存
            if (activeInterceptor instanceof WindowsWinDivertInterceptor) {
                ((WindowsWinDivertInterceptor) activeInterceptor).clearRuleMatchCache();
            }
            
            logger.info("代理规则已更新，共 {} 条规则", rules.size());
        }
    }
    
    /**
     * 获取流量统计
     */
    public Map<String, TrafficStats> getTrafficStats() {
        return new ConcurrentHashMap<>(trafficStats);
    }
    
    /**
     * 清除流量统计
     */
    public void clearTrafficStats() {
        trafficStats.clear();
    }
    
    /**
     * 获取所有代理服务器配置
     */
    public Map<String, ProxyServerConfig> getProxyServerMap() {
        return new ConcurrentHashMap<>(proxyServerMap);
    }
    
    /**
     * 根据 ID 获取代理服务器配置
     */
    public ProxyServerConfig getProxyServer(String id) {
        return proxyServerMap.get(id);
    }
    
    /**
     * 记录流量
     */
    public void recordTraffic(String appName, long upload, long download) {
        TrafficStats stats = trafficStats.computeIfAbsent(appName, k -> 
            TrafficStats.builder().appName(k).build()
        );
        stats.incrementRequests();
        stats.addUpload(upload);
        stats.addDownload(download);
    }
}
