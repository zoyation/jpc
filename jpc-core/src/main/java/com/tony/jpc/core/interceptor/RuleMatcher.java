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
     * 根据域名匹配规则
     * @param domain 域名
     * @return 匹配的规则
     */
    public ProxyRule matchByDomain(String domain) {
        if (rules == null || domain == null || domain.trim().isEmpty()) {
            return null;
        }
        
        for (ProxyRule rule : rules) {
            if (rule.getDomainPattern() == null) {
                continue;
            }
            
            // 通配符匹配域名
            String pattern = rule.getDomainPattern();
            if (pattern.startsWith("*.")) {
                String suffix = pattern.substring(1); // .example.com
                if (domain.endsWith(suffix)) {
                    logger.debug("匹配到域名规则：{} -> {}", domain, rule.getProtocol());
                    return rule;
                }
            } else if (pattern.equals(domain)) {
                logger.debug("精确匹配域名规则：{} -> {}", domain, rule.getProtocol());
                return rule;
            }
        }
        
        return null;
    }
    
    /**
     * 根据 URL 匹配规则
     * @param url 完整 URL
     * @return 匹配的规则
     */
    public ProxyRule matchByUrl(String url) {
        if (rules == null || url == null || url.trim().isEmpty()) {
            return null;
        }
        
        for (ProxyRule rule : rules) {
            if (rule.getUrlPattern() == null) {
                continue;
            }
            
            try {
                Pattern pattern = Pattern.compile(rule.getUrlPattern(), Pattern.CASE_INSENSITIVE);
                if (pattern.matcher(url).find()) {
                    logger.debug("匹配到 URL 规则：{} -> {}", url, rule.getProtocol());
                    return rule;
                }
            } catch (Exception e) {
                logger.warn("URL 正则表达式错误：{}", rule.getUrlPattern(), e);
            }
        }
        
        return null;
    }
    
    /**
     * 综合匹配（优先级：应用路径 > 应用名称 > URL > 域名）
     * @param appName 应用名称
     * @param appPath 应用路径
     * @param url URL
     * @return 匹配的规则
     */
    public ProxyRule match(String appName, String appPath, String url) {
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
        
        // 3. 匹配 URL
        if (url != null && !url.trim().isEmpty()) {
            ProxyRule rule = matchByUrl(url);
            if (rule != null) {
                return rule;
            }
        }
        
        // 4. 匹配域名（从 URL 中提取）
        if (url != null && !url.trim().isEmpty()) {
            try {
                String domain = extractDomain(url);
                if (domain != null && !domain.trim().isEmpty()) {
                    ProxyRule rule = matchByDomain(domain);
                    if (rule != null) {
                        return rule;
                    }
                }
            } catch (Exception e) {
                logger.debug("提取域名失败：{}", url);
            }
        }
        
        return null;
    }
    
    /**
     * 从 URL 中提取域名
     */
    private String extractDomain(String url) {
        try {
            // 简单实现，实际应该使用 URI 解析
            if (url.startsWith("http://")) {
                url = url.substring(7);
            } else if (url.startsWith("https://")) {
                url = url.substring(8);
            }
            
            int slashIndex = url.indexOf('/');
            if (slashIndex > 0) {
                url = url.substring(0, slashIndex);
            }
            
            int portIndex = url.indexOf(':');
            if (portIndex > 0) {
                url = url.substring(0, portIndex);
            }
            
            return url;
        } catch (Exception e) {
            return null;
        }
    }
}
