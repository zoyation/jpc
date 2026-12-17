package com.tony.jpc.server;

import com.tony.jpc.common.constant.JpcConstants;
import com.tony.jpc.common.model.JpcConfig;
import com.tony.jpc.common.model.ProxyRule;
import com.tony.jpc.common.util.JsonUtil;
import com.tony.jpc.common.util.OsUtil;
import com.tony.jpc.core.interceptor.NetworkInterceptorManager;
import com.tony.jpc.server.service.ConfigService;
import com.tony.jpc.server.service.TrafficMonitorService;
import com.tony.jpc.server.web.WebServer;
import io.vertx.core.Vertx;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.file.Paths;

/**
 * JPC 服务主程序
 */
public class JpcServerApplication {

    private static final Logger logger = LoggerFactory.getLogger(JpcServerApplication.class);

    private final Vertx vertx = Vertx.vertx();
    private NetworkInterceptorManager interceptorManager;
    private WebServer webServer;
    private ConfigService configService;
    private TrafficMonitorService trafficMonitorService;

    /**
     * 配置目录
     */
    private final String configDir;

    /**
     * JPC 配置
     */
    private JpcConfig config;

    public JpcServerApplication() {
        // 初始化配置目录
        this.configDir = initializeConfigDirectory();
    }

    /**
     * 启动应用
     */
    public void start() {
        logger.info("========================================");
        logger.info("{} v{} 启动中...", JpcConstants.APP_NAME, JpcConstants.APP_VERSION);
        logger.info("操作系统：{} {}", OsUtil.getOsType(), OsUtil.getOsVersion());
        logger.info("Java 版本：{}", OsUtil.getJavaVersion());
        logger.info("========================================");

        try {
            // 1. 加载配置
            loadConfig();

            // 2. 初始化服务
            initServices();

            // 3. 启动网络拦截器
            startNetworkInterceptor();

            // 4. 启动 Web 服务
            startWebServer();

            logger.info("========================================");
            logger.info("{} 启动完成!", JpcConstants.APP_NAME);
            logger.info("Web 管理界面：http://localhost:{}", config.getWebPort());
            logger.info("========================================");

        } catch (Exception e) {
            logger.error("启动失败", e);
            shutdown();
        }
    }

    /**
     * 初始化配置目录
     */
    private String initializeConfigDirectory() {
        // 优先使用 -Dconfig.dir 指定的目录（打包成 exe 后由启动参数指定），
        // 未指定时使用工作目录下的 conf
        String configDir = System.getProperty(JpcConstants.CONFIG_DIR_PROPERTY);
        if (configDir == null || configDir.trim().isEmpty()) {
            configDir = Paths.get(System.getProperty("user.dir"), JpcConstants.CONFIG_DIR).toString();
        }

        File dir = new File(configDir);
        if (!dir.exists()) {
            dir.mkdirs();
            logger.info("创建配置目录：{}", configDir);
        }

        return configDir;
    }

    /**
     * 加载配置
     */
    private void loadConfig() {
        try {
            this.config = JsonUtil.loadConfig(configDir);
            logger.info("配置加载成功：web地址=http://127.0.0.1:{}", config.getWebPort());
        } catch (Exception e) {
            logger.warn("配置加载失败，使用默认配置", e);
            this.config = JpcConfig.builder().build();
        }
    }

    /**
     * 初始化服务
     */
    private void initServices() {
        // 配置服务
        this.configService = new ConfigService(configDir, config);

        // 流量监控服务
        this.trafficMonitorService = new TrafficMonitorService();

        logger.info("服务初始化完成");
    }

    /**
     * 启动网络拦截器
     */
    private void startNetworkInterceptor() {
        if (config.getRules() == null || config.getRules().isEmpty()) {
            logger.info("未配置代理规则，跳过网络拦截器启动（添加规则后会自动启动）");
            return;
        }
        ensureInterceptorRunning();
    }

    /**
     * 确保拦截器处于运行状态且规则为最新。
     * 规则变更（Web 端增删改）时回调：未启动则启动，已运行则热更新规则。
     */
    private synchronized void ensureInterceptorRunning() {
        java.util.List<ProxyRule> rules = config.getRules();
        if (rules == null || rules.isEmpty()) {
            return;
        }

        if (interceptorManager != null) {
            // 已在运行：热更新规则
            interceptorManager.updateRules(rules);
            return;
        }

        this.interceptorManager = new NetworkInterceptorManager();

        // 在独立线程中启动拦截器
        Thread interceptorThread = new Thread(() -> {
            try {
                // 传入规则和代理服务器配置
                int proxyPort = config.getProxyPort() != null
                        ? config.getProxyPort() : com.tony.jpc.common.constant.JpcConstants.DEFAULT_PROXY_PORT;
                interceptorManager.start(rules, config.getProxyServers(), proxyPort);
            } catch (Exception e) {
                logger.error("启动网络拦截器失败", e);
            }
        });
        interceptorThread.setDaemon(true);
        interceptorThread.start();

        logger.info("网络拦截器服务已启动，监听系统网络请求");
        logger.info("已配置 {} 个代理服务器",
                config.getProxyServers() != null ? config.getProxyServers().size() : 0);
    }

    /**
     * 启动 Web 服务
     */
    private void startWebServer() {
        this.webServer = new WebServer(vertx, config, configService, trafficMonitorService);
        // 规则增删改后同步给拦截器（含首次启动）
        webServer.setRulesChangeListener(this::ensureInterceptorRunning);
        webServer.start();
        logger.info("Web 服务已启动");
    }

    /**
     * 关闭应用
     */
    public void shutdown() {
        logger.info("正在关闭应用...");

        // 关闭 Web 服务
        if (webServer != null) {
            webServer.stop();
        }

        // 关闭网络拦截器
        if (interceptorManager != null) {
            interceptorManager.stop();
        }

        // 关闭 Vert.x
        if (vertx != null) {
            vertx.close();
        }

        logger.info("应用已关闭");
    }

    /**
     * 主函数
     */
    public static void main(String[] args) {
        JpcServerApplication app = new JpcServerApplication();

        // 添加关闭钩子
        Runtime.getRuntime().addShutdownHook(new Thread(app::shutdown));

        // 启动应用
        app.start();
    }
}
