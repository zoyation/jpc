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
     * 根据目标地址匹配规则（支持IP、域名及通配符）
     * @param host 目标主机（IP或域名）
     * @return 匹配的规则
     */
    public ProxyRule matchByTargetHost(String host) {
        if (rules == null || host == null || host.trim().isEmpty()) {
            return null;
        }
        
        for (ProxyRule rule : rules) {
            if (rule.getTargetHosts() == null || rule.getTargetHosts().trim().isEmpty()) {
                continue;
            }
            
            // 支持多个目标地址组合（逗号分隔）
            String[] targets = rule.getTargetHosts().split(",");
            for (String target : targets) {
                target = target.trim();
                if (target.isEmpty()) {
                    continue;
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
     * 综合匹配（优先级：应用路径 > 应用名称 > 目标地址）
     * @param appName 应用名称
     * @param appPath 应用路径
     * @param targetHost 目标主机（IP或域名）
     * @return 匹配的规则
     */
    public ProxyRule match(String appName, String appPath, String targetHost) {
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
        
        // 3. 匹配目标地址（IP或域名）
        if (targetHost != null && !targetHost.trim().isEmpty()) {
            ProxyRule rule = matchByTargetHost(targetHost);
            if (rule != null) {
                return rule;
            }
        }
        
        return null;
    }
}
