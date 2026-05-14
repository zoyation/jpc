package com.tony.jpc.common.constant;

/**
 * JPC 常量定义
 */
public class JpcConstants {

    /**
     * 应用名称
     */
    public static final String APP_NAME = "JPC";

    /**
     * 应用版本
     */
    public static final String APP_VERSION = "1.0.0";

    /**
     * 配置目录
     */
    public static final String CONFIG_DIR = "conf";

    /**
     * 日志目录
     */
    public static final String LOG_DIR = "log";

    /**
     * 数据目录
     */
    public static final String DATA_DIR = "data";

    // ==================== 代理协议相关 ====================

    /**
     * SOCKS5 代理
     */
    public static final String PROXY_SOCKS5 = "SOCKS5";

    /**
     * SOCKS4 代理
     */
    public static final String PROXY_SOCKS4 = "SOCKS4";

    /**
     * HTTP 代理
     */
    public static final String PROXY_HTTP = "HTTP";

    /**
     * HTTPS 代理
     */
    public static final String PROXY_HTTPS = "HTTPS";

    /**
     * JRP P2P 代理（基于 WebSocket 打洞）
     */
    public static final String PROXY_JRP_P2P = "JRP_P2P";

    /**
     * 直连（不使用代理）
     */
    public static final String PROXY_DIRECT = "DIRECT";

    // ==================== 端口配置 ====================

    /**
     * 默认本地代理监听端口
     */
    public static final int DEFAULT_PROXY_PORT = 8888;

    /**
     * 默认 Web 管理端口
     */
    public static final int DEFAULT_WEB_PORT = 8080;

    // ==================== 操作系统类型 ====================

    /**
     * Windows
     */
    public static final String OS_WINDOWS = "windows";

    /**
     * Linux
     */
    public static final String OS_LINUX = "linux";

    /**
     * macOS
     */
    public static final String OS_MAC = "mac";

    // ==================== 配置文件名 ====================

    /**
     * 主配置文件
     */
    public static final String CONFIG_FILE = "jpc-config.json";

    /**
     * 代理规则配置文件
     */
    public static final String RULES_FILE = "proxy-rules.json";

    /**
     * 流量统计文件
     */
    public static final String TRAFFIC_FILE = "traffic-stats.json";

    // ==================== HTTP 响应头 ====================

    /**
     * Content-Type: application/json
     */
    public static final String CONTENT_TYPE_JSON = "application/json; charset=utf-8";

    /**
     * Content-Type: text/html
     */
    public static final String CONTENT_TYPE_HTML = "text/html; charset=utf-8";
}
