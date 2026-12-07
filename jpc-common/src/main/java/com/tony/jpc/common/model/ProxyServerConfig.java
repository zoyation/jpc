package com.tony.jpc.common.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 代理服务器配置
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProxyServerConfig {

    /**
     * 服务器地址
     */
    private String host;

    /**
     * 服务器端口
     */
    private Integer port;

    /**
     * 代理协议类型 (SOCKS5, SOCKS4, HTTP, HTTPS)
     */
    private String protocol;

    /**
     * 用户名（可选）
     */
    private String username;

    /**
     * 密码（可选）
     */
    private String password;

    /**
     * 是否启用认证
     */
    @Builder.Default
    private Boolean authEnabled = false;

    /**
     * 用户ID（SOCKS4专用）
     */
    private String userId;

    /**
     * 是否使用SOCKS4A扩展协议（SOCKS4专用）
     */
    @Builder.Default
    private Boolean socks4a = false;

    /**
     * 是否启用
     */
    @Builder.Default
    private Boolean enabled = true;

    /**
     * 连接超时时间（毫秒）
     */
    @Builder.Default
    private Integer connectTimeout = 10000;

    /**
     * 读取超时时间（毫秒）
     */
    @Builder.Default
    private Integer readTimeout = 30000;

    /**
     * 连接池最大连接数（空闲 + 在途 + 使用中）
     */
    @Builder.Default
    private Integer maxConnections = 100;

    /**
     * 连接池最小空闲连接数（预热目标）
     */
    @Builder.Default
    private Integer minIdleConnections = 5;

    /**
     * 备注
     */
    private String remark;

    /**
     * 测试地址（用于测试代理连接）
     */
    private String testAddress;

    /**
     * 获取完整的代理地址
     */
    @JsonIgnore
    public String getProxyAddress() {
        return host + ":" + port;
    }

    /**
     * 验证配置是否有效
     */
    @JsonIgnore
    public boolean isValid() {
        return host != null && !host.isEmpty()
                && port != null && port > 0 && port <= 65535
                && protocol != null && !protocol.isEmpty();
    }
}
