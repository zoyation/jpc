package com.tony.jpc.core.interceptor;

import com.tony.jpc.common.model.ProxyRule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 规则匹配引擎 - 根据应用名称、域名等匹配代理规则
 */
public class RuleMatcher {

    private static final Logger logger = LoggerFactory.getLogger(RuleMatcher.class);
    
    /** 当前生效的规则列表（按优先级排序） */
    private List<ProxyRule> rules;
    
    public RuleMatcher() {
    }
    
    /**
     * 更新规则列表
     */
    public void updateRules(List<ProxyRule> rules) {
        if (rules == null || rules.isEmpty()) {
            this.rules = null;
            return;
        }
        
        // 按优先级排序（数字越小优先级越高）
        this.rules = rules.stream()
            .filter(ProxyRule::getEnabled)
            .sorted(Comparator.comparingInt(ProxyRule::getPriority))
            .toList();
        
        logger.debug("规则已更新，有效规则数：{}", this.rules.size());
    }
    
    /**
     * 根据应用名称匹配规则
     * @param appName 应用进程名
     * @return 匹配的规则，如果没有匹配则返回 null
     */
    public ProxyRule matchByAppName(String appName) {
        if (rules == null || appName == null || appName.trim().isEmpty()) {
            return null;
        }
        
        for (ProxyRule rule : rules) {
            if (rule.getAppName() == null) {
                continue;
            }
            
            // 精确匹配应用名称
            if (rule.getAppName().equalsIgnoreCase(appName)) {
                logger.debug("匹配到应用规则：{} -> {}", appName, rule.getProtocol());
                return rule;
            }
            
            // 通配符匹配
            if (rule.getAppName().contains("*")) {
                String regex = rule.getAppName().replace(".", "\\.").replace("*", ".*");
                if (appName.matches(regex)) {
                    logger.debug("通配符匹配应用规则：{} -> {}", appName, rule.getProtocol());
                    return rule;
                }
            }
        }
        
        return null;
    }
    
    /**
     * 根据应用路径匹配规则
     * @param appPath 应用完整路径
     * @return 匹配的规则
     */
    public ProxyRule matchByAppPath(String appPath) {
        if (rules == null || appPath == null || appPath.trim().isEmpty()) {
            return null;
        }
        
        for (ProxyRule rule : rules) {
            if (rule.getAppPath() == null) {
                continue;
            }
            
            if (appPath.equals(rule.getAppPath())) {
                logger.debug("匹配到应用路径规则：{} -> {}", appPath, rule.getProtocol());
                return rule;
            }
        }
        
        return null;
    }
    
    /**
     * 根据目标地址匹配规则（支持IP、CIDR网段、域名及通配符，并校验目标端口）
     * @param host 目标主机（IP或域名）
     * @param port 目标端口（<=0 时不过滤端口）
     * @return 匹配的规则
     */
    public ProxyRule matchByTargetHost(String host, int port) {
        if (rules == null || host == null || host.trim().isEmpty()) {
            return null;
        }

        for (ProxyRule rule : rules) {
            if (rule.getTargetHosts() == null || rule.getTargetHosts().trim().isEmpty()) {
                continue;
            }

            // 端口规则过滤（未配置 targetPorts 时匹配所有端口）
            if (!matchesTargetPorts(rule, port)) {
                continue;
            }

            // 支持多个目标地址组合（逗号分隔）
            String[] targets = rule.getTargetHosts().split(",");
            for (String target : targets) {
                target = target.trim();
                if (target.isEmpty()) {
                    continue;
                }

                // CIDR 网段匹配（如 192.168.0.0/16）
                if (matchesCidr(host, target)) {
                    logger.debug("CIDR 匹配目标地址：{} -> {}", host, rule.getAction());
                    return rule;
                }

                // 精确匹配
                if (target.equalsIgnoreCase(host)) {
                    logger.debug("精确匹配目标地址：{} -> {}", host, rule.getAction());
                    return rule;
                }

                // 通配符匹配
                if (target.contains("*")) {
                    // 将通配符转换为正则表达式
                    String regex = target.replace(".", "\\.").replace("*", ".*");
                    if (host.matches(regex)) {
                        logger.debug("通配符匹配目标地址：{} -> {}", host, rule.getAction());
                        return rule;
                    }
                }
            }
        }

        return null;
    }

    /**
     * 根据目标地址匹配规则（不校验端口，兼容旧调用）
     */
    public ProxyRule matchByTargetHost(String host) {
        return matchByTargetHost(host, 0);
    }

    /**
     * 校验规则的目标端口配置（targetPorts）
     * 支持单个端口（80）、端口范围（8000-9000）及逗号组合（80,443,8000-9000）；
     * 空或 "0" 表示所有端口
     */
    private boolean matchesTargetPorts(ProxyRule rule, int port) {
        String targetPorts = rule.getTargetPorts();
        if (targetPorts == null || targetPorts.trim().isEmpty() || "0".equals(targetPorts.trim())) {
            return true;
        }
        if (port <= 0) {
            // 端口未知时不过滤
            return true;
        }

        for (String part : targetPorts.split(",")) {
            part = part.trim();
            if (part.isEmpty()) {
                continue;
            }
            int dash = part.indexOf('-');
            try {
                if (dash > 0) {
                    int lo = Integer.parseInt(part.substring(0, dash).trim());
                    int hi = Integer.parseInt(part.substring(dash + 1).trim());
                    if (port >= lo && port <= hi) {
                        return true;
                    }
                } else if (port == Integer.parseInt(part)) {
                    return true;
                }
            } catch (NumberFormatException ignored) {
                // 忽略非法端口配置
            }
        }
        return false;
    }

    /**
     * CIDR 网段匹配（仅支持 IPv4，如 192.168.0.0/16）
     */
    private boolean matchesCidr(String host, String target) {
        int slash = target.indexOf('/');
        if (slash <= 0 || slash == target.length() - 1) {
            return false;
        }

        byte[] network = parseIPv4(target.substring(0, slash));
        byte[] ip = parseIPv4(host);
        if (network == null || ip == null) {
            return false;
        }

        int prefix;
        try {
            prefix = Integer.parseInt(target.substring(slash + 1).trim());
        } catch (NumberFormatException e) {
            return false;
        }
        if (prefix < 0 || prefix > 32) {
            return false;
        }

        int mask = prefix == 0 ? 0 : (int) (0xFFFFFFFFL << (32 - prefix));
        return (toInt(ip) & mask) == (toInt(network) & mask);
    }

    /**
     * 解析点分十进制 IPv4 地址，非法时返回 null
     */
    private byte[] parseIPv4(String addr) {
        if (addr == null) {
            return null;
        }
        String[] parts = addr.trim().split("\\.");
        if (parts.length != 4) {
            return null;
        }
        byte[] bytes = new byte[4];
        try {
            for (int i = 0; i < 4; i++) {
                int value = Integer.parseInt(parts[i]);
                if (value < 0 || value > 255) {
                    return null;
                }
                bytes[i] = (byte) value;
            }
        } catch (NumberFormatException e) {
            return null;
        }
        return bytes;
    }

    private int toInt(byte[] ip) {
        return ((ip[0] & 0xFF) << 24) | ((ip[1] & 0xFF) << 16) | ((ip[2] & 0xFF) << 8) | (ip[3] & 0xFF);
    }

    /**
     * 从 URL 中提取 host（去掉协议、用户信息和端口）
     */
    private String extractHostFromUrl(String url) {
        try {
            int schemeEnd = url.indexOf("://");
            String rest = schemeEnd >= 0 ? url.substring(schemeEnd + 3) : url;

            int pathStart = rest.indexOf('/');
            String authority = pathStart >= 0 ? rest.substring(0, pathStart) : rest;

            // 去掉用户信息
            int at = authority.lastIndexOf('@');
            if (at >= 0) {
                authority = authority.substring(at + 1);
            }

            // IPv6 字面量
            if (authority.contains("]")) {
                int rb = authority.indexOf(']');
                return authority.substring(0, rb + 1);
            }

            int colon = authority.lastIndexOf(':');
            return colon > 0 ? authority.substring(0, colon) : authority;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 综合匹配（优先级：应用路径 > 应用名称 > 目标地址）
     * @param appName 应用名称
     * @param appPath 应用路径
     * @param url HTTP 请求 URL（可选，会从中解析出 host 参与匹配）
     * @param dstHost 目标主机（IP或域名，来自数据包目标地址）
     * @param dstPort 目标端口
     * @return 匹配的规则
     */
    public ProxyRule match(String appName, String appPath, String url, String dstHost, int dstPort) {
        if(dstHost.equals("192.168.1.34")){
            logger.debug("match");
        }
        // 1. 优先匹配应用路径
        if (appPath != null && !appPath.trim().isEmpty()) {
            ProxyRule rule = matchByAppPath(appPath);
            if (rule != null) {
                return rule;
            }
        }

        // 2. 匹配应用名称
        if (appName != null && !appName.trim().isEmpty()) {
            ProxyRule rule = matchByAppName(appName);
            if (rule != null) {
                return rule;
            }
        }

        // 3. 匹配目标地址：优先用数据包目标 IP/域名，其次从 URL 中解析 host
        String host = (dstHost != null && !dstHost.trim().isEmpty()) ? dstHost : extractHostFromUrl(url);
        if (host != null && !host.trim().isEmpty()) {
            ProxyRule rule = matchByTargetHost(host, dstPort);
            if (rule != null) {
                return rule;
            }
        }

        return null;
    }

    /**
     * 综合匹配（兼容旧签名，targetHost 会参与地址匹配）
     */
    public ProxyRule match(String appName, String appPath, String targetHost) {
        return match(appName, appPath, null, targetHost, 0);
    }
}
