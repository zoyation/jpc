package com.tony.jpc.common.model;

import com.tony.jpc.common.constant.JpcConstants;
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
    
    /** 操作类型：DIRECT(直连), BLOCK(终止), PROXY(代理) */
    @Builder.Default
    private String action = JpcConstants.ACTION_PROXY;

    /** 使用的代理服务器索引（对应代理服务器列表的索引） */
    @Builder.Default
    private Integer proxyServerIndex = -1;

    /** 使用的代理服务器 ID（已废弃，保留以兼容旧数据） */
    private String proxyServerId;

    /** 代理协议类型 */
    private String protocol;

    /** 是否启用此规则 */
    @Builder.Default
    private Boolean enabled = true;
    
    /** 规则描述 */
    private String description;
    
    /** 匹配的目标地址模式（可选，支持IP、域名及通配符）
     * 支持格式：
     * - 单个IP/域名：192.168.1.100 或 www.example.com
     * - 通配符：192.168.1.* 或 *.google.com
     * - 多个组合：192.168.1.*,*.example.com,10.0.0.1
     */
    private String targetHosts;
    
    /** 目标端口配置（可选）
     * 支持格式：
     * - 单个端口：80
     * - 端口范围：8000-9000
     * - 多个端口/范围组合：80,443,8000-9000
     * - 空或"0"表示所有端口
     */
    private String targetPorts;
    
    /** 优先级（数字越小优先级越高） */
    @Builder.Default
    private Integer priority = 100;
    
    /** 创建时间 */
    private Long createTime;
    
    /** 更新时间 */
    private Long updateTime;
}
