package com.tony.jpc.common.model;

import com.tony.jpc.common.constant.JpcConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * JPC 配置管理
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class JpcConfig {

    /** Web 管理界面端口 */
    @Builder.Default
    private Integer webPort = JpcConstants.DEFAULT_WEB_PORT;

    /** 本地透明代理监听端口（Linux/macOS 防火墙重定向目标） */
    @Builder.Default
    private Integer proxyPort = JpcConstants.DEFAULT_PROXY_PORT;

    /** 是否启用系统代理（预留配置项） */
    @Builder.Default
    private Boolean enableSystemProxy = false;

    /** 代理服务器列表 */
    @Builder.Default
    private List<ProxyServerConfig> proxyServers = new ArrayList<>();
    
    /** 代理规则列表 */
    @Builder.Default
    private List<ProxyRule> rules = new ArrayList<>();
    
    /** 日志级别 (DEBUG, INFO, WARN, ERROR) */
    @Builder.Default
    private String logLevel = "INFO";
    
    /** 是否记录详细日志 */
    @Builder.Default
    private Boolean verboseLogging = false;
    
    /** 流量统计保留天数 */
    @Builder.Default
    private Integer statsRetentionDays = 30;
    
    /** 开机自启动 */
    @Builder.Default
    private Boolean autoStart = false;
    
    /**
     * 根据 ID 获取代理服务器配置
     */
    public ProxyServerConfig getProxyServerById(String id) {
        if (proxyServers == null || id == null) {
            return null;
        }
        return proxyServers.stream()
            .filter(server -> id.equals(server.toString()))
            .findFirst()
            .orElse(null);
    }
    
    /**
     * 添加代理服务器
     */
    public void addProxyServer(ProxyServerConfig server) {
        if (this.proxyServers == null) {
            this.proxyServers = new ArrayList<>();
        }
        this.proxyServers.add(server);
    }
    
    /**
     * 根据索引移除代理服务器
     */
    public boolean removeProxyServer(int index) {
        if (this.proxyServers == null || index < 0 || index >= this.proxyServers.size()) {
            return false;
        }
        this.proxyServers.remove(index);
        return true;
    }
}
