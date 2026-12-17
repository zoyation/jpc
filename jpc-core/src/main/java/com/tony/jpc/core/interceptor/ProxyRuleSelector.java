package com.tony.jpc.core.interceptor;

import com.tony.jpc.common.model.ProxyRule;
import com.tony.jpc.common.model.ProxyServerConfig;

import java.util.List;

/**
 * 代理规则/代理服务器的公共选择逻辑。
 * <p>
 * 从 Windows 拦截器抽离，供 WinDivert、Linux、macOS 三种拦截器共用，避免各平台重复实现
 * 相同的"规则 → 上游代理"决策与回环防护判断。
 */
public final class ProxyRuleSelector {

    /** 系统服务端口，直接放行不代理：DNS, DHCP, NTP, NetBIOS, SSDP, mDNS, LLMNR */
    private static final int[] BYPASS_DST_PORTS = {53, 67, 68, 123, 137, 138, 139, 445, 1900, 5353, 5355};

    private ProxyRuleSelector() {
    }

    /**
     * 查找规则对应的代理服务器配置。
     * 优先使用 proxyServerIndex（当前 UI 的配置方式），其次兼容旧的 proxyServerId（host:port），
     * 均无效时回退到第一个启用的代理服务器。
     */
    public static ProxyServerConfig findProxyServer(ProxyRule rule, List<ProxyServerConfig> proxyServers) {
        if (rule == null || proxyServers == null || proxyServers.isEmpty()) {
            return null;
        }

        if (rule.getProxyServerIndex() != null && rule.getProxyServerIndex() >= 0
                && rule.getProxyServerIndex() < proxyServers.size()) {
            ProxyServerConfig server = proxyServers.get(rule.getProxyServerIndex());
            if (server != null && server.getEnabled()) {
                return server;
            }
        }

        String proxyServerId = rule.getProxyServerId();
        if (proxyServerId != null && !proxyServerId.isEmpty()) {
            for (ProxyServerConfig server : proxyServers) {
                String id = server.getHost() + ":" + server.getPort();
                if (id.equals(proxyServerId)) {
                    return server;
                }
            }
        }

        for (ProxyServerConfig server : proxyServers) {
            if (server.getEnabled() && server.isValid()) {
                return server;
            }
        }
        return null;
    }

    /**
     * 判断目标是否为代理服务器自身。用于避免代理连接被再次拦截形成递归。
     */
    public static boolean isProxyServerAddress(String dstHost, int dstPort,
                                               List<ProxyServerConfig> proxyServers) {
        if (proxyServers == null || proxyServers.isEmpty() || dstHost == null) {
            return false;
        }
        for (ProxyServerConfig server : proxyServers) {
            if (!server.getEnabled()) {
                continue;
            }
            if (server.getPort() != null && server.getPort() == dstPort
                    && server.getHost() != null && server.getHost().equalsIgnoreCase(dstHost)) {
                return true;
            }
        }
        return false;
    }

    /** 是否为无需代理的系统服务端口 */
    public static boolean isBypassPort(int port) {
        for (int bypassPort : BYPASS_DST_PORTS) {
            if (bypassPort == port) {
                return true;
            }
        }
        return false;
    }

    /** 代理规则的可读标签：优先描述，其次应用名与目标地址 */
    public static String ruleLabel(ProxyRule rule) {
        if (rule == null) {
            return "未匹配";
        }
        if (rule.getDescription() != null && !rule.getDescription().trim().isEmpty()) {
            return rule.getDescription().trim();
        }
        String app = rule.getAppName() == null ? "" : rule.getAppName().trim();
        String targets = rule.getTargetHosts() == null ? "" : rule.getTargetHosts().trim();
        if (!app.isEmpty() && !targets.isEmpty()) {
            return app + " -> " + targets;
        }
        if (!app.isEmpty()) {
            return app;
        }
        if (!targets.isEmpty()) {
            return targets;
        }
        return "规则#" + (rule.getId() == null ? "-" : rule.getId());
    }
}
