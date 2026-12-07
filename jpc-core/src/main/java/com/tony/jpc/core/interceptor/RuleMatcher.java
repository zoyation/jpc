package com.tony.jpc.core.interceptor;

import com.tony.jpc.common.model.ProxyRule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 规则匹配引擎
 * <p>
 * 一条规则命中需要同时满足：（应用名称或应用路径匹配）且（目标地址匹配），见 {@link #match}。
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
            if (matchesAppName(rule, appName)) {
                logger.debug("匹配到应用规则：{} -> {}", appName, rule.getProtocol());
                return rule;
            }
        }
        
        return null;
    }

    /**
     * 规则的应用名称是否命中（精确匹配，忽略大小写；或通配符匹配）
     */
    private boolean matchesAppName(ProxyRule rule, String appName) {
        String pattern = rule.getAppName();
        if (pattern == null || pattern.trim().isEmpty() || appName == null || appName.trim().isEmpty()) {
            return false;
        }
        if (pattern.equalsIgnoreCase(appName)) {
            return true;
        }
        return pattern.contains("*") && matchesWildcard(pattern, appName);
    }

    /**
     * 规则的应用路径是否命中
     */
    private boolean matchesAppPath(ProxyRule rule, String appPath) {
        return rule.getAppPath() != null && appPath != null && appPath.equals(rule.getAppPath());
    }

    /**
     * 通配符匹配：* 匹配任意字符，其余按字面比较
     */
    private boolean matchesWildcard(String pattern, String value) {
        String regex = pattern.replace(".", "\\.").replace("*", ".*");
        return value.matches(regex);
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
            if (matchesAppPath(rule, appPath)) {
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
            if (matchesTarget(rule, host, port)) {
                return rule;
            }
        }

        return null;
    }

    /**
     * 规则的目标地址（含端口）是否命中。未配置目标地址的规则在这里视为不命中。
     */
    private boolean matchesTarget(ProxyRule rule, String host, int port) {
        if (rule.getTargetHosts() == null || rule.getTargetHosts().trim().isEmpty()) {
            return false;
        }

        // 端口规则过滤（未配置 targetPorts 时匹配所有端口）
        if (!matchesTargetPorts(rule, port)) {
            return false;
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
                return true;
            }

            // 精确匹配
            if (target.equalsIgnoreCase(host)) {
                logger.debug("精确匹配目标地址：{} -> {}", host, rule.getAction());
                return true;
            }

            // 通配符匹配
            if (target.contains("*") && matchesWildcard(target, host)) {
                logger.debug("通配符匹配目标地址：{} -> {}", host, rule.getAction());
                return true;
            }
        }

        return false;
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
     * 综合匹配。一条规则必须同时满足两个条件才算命中，按优先级返回第一条命中的规则：
     * <ol>
     *   <li>应用名称或应用路径匹配（任一即可）；</li>
     *   <li>目标地址匹配：规则配置了 targetHosts 时，数据包目标 IP 或 HTTP 请求中的域名
     *       必须命中其一，且目标端口满足 targetPorts；规则未配置 targetHosts 时不限制目标地址。</li>
     * </ol>
     * @param appName 应用名称
     * @param appPath 应用路径
     * @param url HTTP 请求 URL（可选，会从中解析出 host 参与目标地址匹配）
     * @param dstHost 目标主机（IP或域名，来自数据包目标地址）
     * @param dstPort 目标端口
     * @return 匹配的规则，没有则返回 null
     */
    public ProxyRule match(String appName, String appPath, String url, String dstHost, int dstPort) {
        if (rules == null) {
            return null;
        }

        String urlHost = extractHostFromUrl(url);

        for (ProxyRule rule : rules) {
            // 条件一：应用名称或应用路径匹配
            if (!matchesAppName(rule, appName) && !matchesAppPath(rule, appPath)) {
                continue;
            }

            // 条件二：目标地址必须匹配
            if (!matchesTargetCondition(rule, dstHost, urlHost, dstPort)) {
                continue;
            }

            logger.debug("规则命中：{} -> {}", rule.getAppName(), rule.getAction());
            return rule;
        }

        return null;
    }

    /**
     * 目标地址条件。未配置 targetHosts 的规则对目标地址不做限制（等同于匹配所有地址）。
     */
    private boolean matchesTargetCondition(ProxyRule rule, String dstHost, String urlHost, int dstPort) {
        if (rule.getTargetHosts() == null || rule.getTargetHosts().trim().isEmpty()) {
            return true;
        }
        if (dstHost != null && !dstHost.trim().isEmpty() && matchesTarget(rule, dstHost, dstPort)) {
            return true;
        }
        // 数据包目标总是 IP；HTTP 请求（如 CONNECT）里带域名时，域名也参与匹配，使 *.example.com 这类规则能命中
        return urlHost != null && !urlHost.isBlank() && !urlHost.equals(dstHost)
                && matchesTarget(rule, urlHost, dstPort);
    }

    /**
     * 综合匹配（兼容旧签名，targetHost 会参与地址匹配）
     */
    public ProxyRule match(String appName, String appPath, String targetHost) {
        return match(appName, appPath, null, targetHost, 0);
    }
}
