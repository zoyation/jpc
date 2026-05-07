package com.tony.jpc.common.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 代理规则配置 - 按应用名称配置
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProxyRule {

    /** 规则 ID */
    private String id;
    
    /** 应用名称（进程名，如 chrome.exe, idea64.exe） */
    private String appName;
    
    /** 应用路径（可选，用于精确匹配） */
    private String appPath;
    
    /** 使用的代理服务器 ID */
    private String proxyServerId;
    
    /** 代理协议类型 */
    private String protocol;
    
    /** 是否启用此规则 */
    private Boolean enabled = true;
    
    /** 规则描述 */
    private String description;
    
    /** 匹配的域名模式（可选，支持通配符） */
    private String domainPattern;
    
    /** 匹配的 URL 模式（可选） */
    private String urlPattern;
    
    /** 优先级（数字越小优先级越高） */
    private Integer priority = 100;
    
    /** 创建时间 */
    private Long createTime;
    
    /** 更新时间 */
    private Long updateTime;
}
