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
     * 直连（不使用代理）
     */
    public static final String PROXY_DIRECT = "DIRECT";

    // ==================== 规则动作 ====================

    /**
     * 规则动作：走代理
     */
    public static final String ACTION_PROXY = "PROXY";

    /**
     * 规则动作：直连
     */
    public static final String ACTION_DIRECT = "DIRECT";

    /**
     * 规则动作：阻断
     */
    public static final String ACTION_BLOCK = "BLOCK";

    // ==================== 通用值 ====================

    /**
     * 无法识别应用时的兜底名称
     */
    public static final String UNKNOWN_APP = "unknown";

    /**
     * 监听所有网卡地址
     */
    public static final String BIND_ALL_ADDRESS = "0.0.0.0";

    /**
     * 本机回环地址
     */
    public static final String LOOPBACK_ADDRESS = "127.0.0.1";

    // ==================== Web 路径前缀 ====================

    /**
     * 前端页面统一前缀（页面与静态资源都在 /jpc/ 下）
     */
    public static final String WEB_BASE_PATH = "/jpc";

    /**
     * 后端接口统一前缀
     */
    public static final String API_BASE_PATH = WEB_BASE_PATH + "/api";

    // ==================== 端口配置 ====================

    /**
     * 默认本地代理监听端口
     */
    public static final int DEFAULT_PROXY_PORT = 8888;

    /**
     * 默认 Web 管理端口
     */
    public static final int DEFAULT_WEB_PORT = 9090;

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

    // ==================== 系统属性 ====================

    /**
     * 配置目录系统属性（-Dconfig.dir=...，不设则默认工作目录下的 conf）
     */
    public static final String CONFIG_DIR_PROPERTY = "config.dir";

    /**
     * 日志目录系统属性（-Dlog.dir=...，由 logback.xml 使用）
     */
    public static final String LOG_DIR_PROPERTY = "log.dir";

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
