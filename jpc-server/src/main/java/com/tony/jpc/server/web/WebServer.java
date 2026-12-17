package com.tony.jpc.server.web;

import com.tony.jpc.common.constant.JpcConstants;
import com.tony.jpc.common.model.JpcConfig;
import com.tony.jpc.common.model.ProxyRule;
import com.tony.jpc.common.model.ProxyServerConfig;
import com.tony.jpc.common.util.JsonUtil;
import com.tony.jpc.core.util.ProcessInfoUtil;
import com.tony.jpc.server.service.ConfigService;
import com.tony.jpc.server.service.TrafficMonitorService;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerOptions;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.handler.BodyHandler;
import io.vertx.ext.web.handler.CorsHandler;
import io.vertx.ext.web.handler.StaticHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Web 管理服务器 - 基于 Vert.x
 */
public class WebServer {

    private static final Logger logger = LoggerFactory.getLogger(WebServer.class);

    private final Vertx vertx;
    private final JpcConfig config;
    private final ConfigService configService;
    private final TrafficMonitorService trafficMonitorService;

    private HttpServer httpServer;

    /**
     * 代理规则变更监听器（规则增删改成功后触发，用于通知拦截器热更新）
     */
    private Runnable rulesChangeListener;

    public WebServer(Vertx vertx, JpcConfig config,
                     ConfigService configService, TrafficMonitorService trafficMonitorService) {
        this.vertx = vertx;
        this.config = config;
        this.configService = configService;
        this.trafficMonitorService = trafficMonitorService;
    }

    /**
     * 注册代理规则变更监听器
     */
    public void setRulesChangeListener(Runnable listener) {
        this.rulesChangeListener = listener;
    }

    /**
     * 规则变更后通知拦截器
     */
    private void onRulesChanged() {
        if (rulesChangeListener != null) {
            try {
                rulesChangeListener.run();
            } catch (Exception e) {
                logger.error("通知拦截器规则变更失败", e);
            }
        }
    }

    /**
     * 启动 Web 服务
     */
    public void start() {
        HttpServerOptions options = new HttpServerOptions()
                .setPort(config.getWebPort())
                .setHost(JpcConstants.BIND_ALL_ADDRESS);

        httpServer = vertx.createHttpServer(options);

        // 创建路由
        Router router = Router.router(vertx);

        // CORS 处理
        router.route().handler(CorsHandler.create()
                .allowedMethod(io.vertx.core.http.HttpMethod.GET)
                .allowedMethod(io.vertx.core.http.HttpMethod.POST)
                .allowedMethod(io.vertx.core.http.HttpMethod.PUT)
                .allowedMethod(io.vertx.core.http.HttpMethod.DELETE)
                .allowedMethod(io.vertx.core.http.HttpMethod.OPTIONS)
                .allowedHeader("*"));

        // Body 处理（必须在路由之前）
        router.route().handler(BodyHandler.create());

        // API 路由（统一前缀 /jpc/api，注册在静态资源之前，保证接口不会被静态处理截获）
        setupApiRoutes(router);

        // 前端页面与静态资源（classpath:web，由 jpc-web 的 vite 构建产出，见 jpc-web/vite.config.js）
        StaticHandler staticHandler = StaticHandler.create("web");
        byte[] webIndexHtml = loadWebIndexHtml();
        router.route(JpcConstants.WEB_BASE_PATH + "/*").handler(ctx -> {
            String path = ctx.request().path();
            // /jpc（无尾斜杠）规范化到 /jpc/
            if (JpcConstants.WEB_BASE_PATH.equals(path)) {
                ctx.response().putHeader("Location", JpcConstants.WEB_BASE_PATH + "/").setStatusCode(302).end();
                return;
            }
            // 带扩展名的请求（js/css/图片等）走静态资源；其余是前端路由（如 /jpc/dashboard），
            // 前端用的是 history 路由，需要回退到 index.html
            if (path.lastIndexOf('.') > path.lastIndexOf('/')) {
                staticHandler.handle(ctx);
                return;
            }
            if (webIndexHtml == null) {
                ctx.response().setStatusCode(404)
                        .end("web/index.html not found, 请先构建前端（jpc-web 下执行 npm run build）");
                return;
            }
            ctx.response()
                    .putHeader("content-type", JpcConstants.CONTENT_TYPE_HTML)
                    .end(Buffer.buffer(webIndexHtml));
        });

        // 根路径等统一跳转到配置页面 /jpc/
        redirectToWebRoot(router, "/");
        redirectToWebRoot(router, "/index.html");

        // 处理 404
        router.route().last().handler(ctx -> {
            if (!ctx.response().ended()) {
                ctx.response().setStatusCode(404).end("Not Found");
            }
        });

        // 启动 HTTP 服务器
        httpServer.requestHandler(router).listen(config.getWebPort()).onComplete(ar -> {
            if (ar.succeeded()) {
                logger.info("Web 服务启动成功，监听端口：{}", config.getWebPort());
            } else {
                logger.error("Web 服务启动失败", ar.cause());
            }
        });
    }

    /**
     * 停止 Web 服务
     */
    public void stop() {
        if (httpServer != null) {
            httpServer.close().onComplete(ar -> {
                        if (ar.succeeded()) {
                            logger.info("Web 服务已关闭");
                        } else {
                            logger.error("Web 服务关闭失败", ar.cause());
                        }
                    }
            );
        }
    }

    /**
     * 设置 API 路由
     */
    private void setupApiRoutes(Router router) {
        // ==================== 配置相关 API ====================

        // 获取配置
        router.get(JpcConstants.API_BASE_PATH + "/config").handler(ctx -> {
            JsonObject response = new JsonObject(JsonUtil.toJson(configService.getConfig()));
            ctx.response()
                    .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                    .end(response.encodePrettily());
        });

        // 更新配置
        router.post(JpcConstants.API_BASE_PATH + "/config").handler(ctx -> {
            try {
                JpcConfig newConfig = JsonUtil.fromJson(ctx.body().asString(), JpcConfig.class);
                // TODO: 实现配置更新逻辑
                ctx.response()
                        .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                        .end("{\"success\": true, \"message\": \"配置已更新\"}");
            } catch (Exception e) {
                ctx.response().setStatusCode(500).end(errorJson(e.getMessage()));
            }
        });

        // ==================== 代理服务器管理 API ====================

        // 获取所有代理服务器
        router.get(JpcConstants.API_BASE_PATH + "/proxy-servers").handler(ctx -> {
            List<ProxyServerConfig> servers = configService.getAllProxyServers();
            JsonObject response = new JsonObject();
            response.put("success", true);
            response.put("data", new io.vertx.core.json.JsonArray(JsonUtil.toJson(servers)));
            ctx.response()
                    .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                    .end(response.encodePrettily());
        });

        // 添加代理服务器
        router.post(JpcConstants.API_BASE_PATH + "/proxy-servers").handler(ctx -> {
            try {
                String body = ctx.body().asString();
                if (body == null || body.isEmpty()) {
                    ctx.response().setStatusCode(400)
                            .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                            .end(errorJson("请求体不能为空"));
                    return;
                }

                ProxyServerConfig server = JsonUtil.fromJson(body, ProxyServerConfig.class);
                ProxyServerConfig added = configService.addProxyServer(server);
                JsonObject response = new JsonObject();
                response.put("success", true);
                response.put("data", new JsonObject(JsonUtil.toJson(added)));
                ctx.response()
                        .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                        .end(response.encodePrettily());
            } catch (Exception e) {
                logger.error("添加代理服务器失败", e);
                ctx.response().setStatusCode(500)
                        .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                        .end(errorJson(e.getMessage()));
            }
        });

        // 更新代理服务器
        router.put(JpcConstants.API_BASE_PATH + "/proxy-servers/:id").handler(ctx -> {
            try {
                String id = ctx.pathParam("id");
                String body = ctx.body().asString();
                if (body == null || body.isEmpty()) {
                    ctx.response().setStatusCode(400)
                            .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                            .end(errorJson("请求体不能为空"));
                    return;
                }

                ProxyServerConfig server = JsonUtil.fromJson(body, ProxyServerConfig.class);
                boolean updated = configService.updateProxyServer(id, server);
                JsonObject response = new JsonObject();
                response.put("success", updated);
                ctx.response()
                        .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                        .end(response.encodePrettily());
            } catch (Exception e) {
                logger.error("更新代理服务器失败", e);
                ctx.response().setStatusCode(500)
                        .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                        .end(errorJson(e.getMessage()));
            }
        });

        // 删除代理服务器
        router.delete(JpcConstants.API_BASE_PATH + "/proxy-servers/:id").handler(ctx -> {
            String id = ctx.pathParam("id");
            boolean deleted = configService.deleteProxyServer(id);
            JsonObject response = new JsonObject();
            response.put("success", deleted);
            ctx.response()
                    .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                    .end(response.encodePrettily());
        });

        // 测试代理连接
        router.post(JpcConstants.API_BASE_PATH + "/proxy-servers/test").handler(ctx -> {
            try {
                String body = ctx.body().asString();
                if (body == null || body.isEmpty()) {
                    ctx.response().setStatusCode(400)
                            .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                            .end(errorJson("请求体不能为空"));
                    return;
                }

                JsonObject requestBody = new JsonObject(body);
                ProxyServerConfig proxyConfig = JsonUtil.fromJson(body, ProxyServerConfig.class);
                // 一次性测试无需预热连接池，避免无谓的预连接
                proxyConfig.setMinIdleConnections(0);
                String testAddress = requestBody.getString("testAddress", "https://www.baidu.com");

                // 异步测试代理连接
                testProxyConnection(proxyConfig, testAddress).onComplete(result -> {
                    JsonObject response = new JsonObject();
                    if (result.succeeded()) {
                        response.put("success", true);
                        response.put("message", "代理测试成功");
                        response.put("data", result.result());
                    } else {
                        response.put("success", false);
                        response.put("message", "代理测试失败: " + result.cause().getMessage());
                    }
                    ctx.response()
                            .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                            .end(response.encodePrettily());
                });
            } catch (Exception e) {
                logger.error("测试代理连接失败", e);
                ctx.response().setStatusCode(500)
                        .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                        .end(errorJson(e.getMessage()));
            }
        });

        // ==================== 代理规则管理 API ====================

        // 获取所有规则
        router.get(JpcConstants.API_BASE_PATH + "/rules").handler(ctx -> {
            List<ProxyRule> rules = configService.getAllRules();
            JsonObject response = new JsonObject();
            response.put("success", true);
            response.put("data", new io.vertx.core.json.JsonArray(JsonUtil.toJson(rules)));
            ctx.response()
                    .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                    .end(response.encodePrettily());
        });

        // 添加规则
        router.post(JpcConstants.API_BASE_PATH + "/rules").handler(ctx -> {
            try {
                String body = ctx.body().asString();
                if (body == null || body.isEmpty()) {
                    ctx.response().setStatusCode(400)
                            .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                            .end(errorJson("请求体不能为空"));
                    return;
                }

                ProxyRule rule = JsonUtil.fromJson(body, ProxyRule.class);
                ProxyRule added = configService.addRule(rule);
                onRulesChanged();
                JsonObject response = new JsonObject();
                response.put("success", true);
                response.put("data", new JsonObject(JsonUtil.toJson(added)));
                ctx.response()
                        .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                        .end(response.encodePrettily());
            } catch (Exception e) {
                logger.error("添加规则失败", e);
                ctx.response().setStatusCode(500)
                        .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                        .end(errorJson(e.getMessage()));
            }
        });

        // 更新规则
        router.put(JpcConstants.API_BASE_PATH + "/rules/:id").handler(ctx -> {
            try {
                String id = ctx.pathParam("id");
                String body = ctx.body().asString();
                if (body == null || body.isEmpty()) {
                    ctx.response().setStatusCode(400)
                            .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                            .end(errorJson("请求体不能为空"));
                    return;
                }

                ProxyRule rule = JsonUtil.fromJson(body, ProxyRule.class);
                boolean updated = configService.updateRule(id, rule);
                if (updated) {
                    onRulesChanged();
                }
                JsonObject response = new JsonObject();
                response.put("success", updated);
                ctx.response()
                        .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                        .end(response.encodePrettily());
            } catch (Exception e) {
                logger.error("更新规则失败", e);
                ctx.response().setStatusCode(500)
                        .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                        .end(errorJson(e.getMessage()));
            }
        });

        // 删除规则
        router.delete(JpcConstants.API_BASE_PATH + "/rules/:id").handler(ctx -> {
            String id = ctx.pathParam("id");
            boolean deleted = configService.deleteRule(id);
            if (deleted) {
                onRulesChanged();
            }
            JsonObject response = new JsonObject();
            response.put("success", deleted);
            ctx.response()
                    .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                    .end(response.encodePrettily());
        });

        // ==================== 进程查询 API ====================

        // 按进程名查找运行中进程的完整路径（规则编辑时自动填充应用路径）
        router.get(JpcConstants.API_BASE_PATH + "/processes/path").handler(ctx -> {
            String name = ctx.request().getParam("name");
            // 进程名不会进入命令行，这里只做基本合法性检查
            if (name == null || !name.matches("[^\\\\/:*?\"<>|\\p{Cntrl}]{1,260}")) {
                ctx.response().setStatusCode(400)
                        .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                        .end(errorJson("进程名不合法"));
                return;
            }

            vertx.executeBlocking(() -> ProcessInfoUtil.getProcessPathsByName(name), false).onComplete(result -> {
                JsonObject response = new JsonObject();
                if (result.succeeded()) {
                    JsonObject data = new JsonObject();
                    data.put("name", name);
                    data.put("paths", new JsonArray(result.result()));
                    response.put("success", true);
                    response.put("data", data);
                } else {
                    logger.error("查找进程路径失败: {}", name, result.cause());
                    response.put("success", false);
                    response.put("message", "查找进程路径失败: " + result.cause().getMessage());
                }
                ctx.response()
                        .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                        .end(response.encodePrettily());
            });
        });

        // ==================== 流量监控 API ====================

        // 获取流量统计
        router.get(JpcConstants.API_BASE_PATH + "/traffic/stats").handler(ctx -> {
            Map<String, Object> stats = new HashMap<>();
            stats.put("total", JsonUtil.toJson(trafficMonitorService.getTotalTrafficStats()));
            stats.put("apps", JsonUtil.toJson(trafficMonitorService.getAllTrafficStats()));

            JsonObject response = new JsonObject();
            response.put("success", true);
            response.put("data", new JsonObject(stats));
            ctx.response()
                    .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                    .end(response.encodePrettily());
        });

        // 实时连接监控聚合接口：统计 + 应用流量 + 活跃/历史连接 + 连接日志
        router.get(JpcConstants.API_BASE_PATH + "/traffic/realtime").handler(ctx -> {
            JsonObject data = new JsonObject();
            data.put("stats", new JsonObject(JsonUtil.toJson(trafficMonitorService.getTotalTrafficStats())));
            data.put("apps", new JsonArray(JsonUtil.toJson(trafficMonitorService.getAllTrafficStats().values())));
            data.put("connectionStats", new JsonObject(JsonUtil.toJson(trafficMonitorService.getConnectionStats())));
            data.put("connections", new JsonArray(JsonUtil.toJson(trafficMonitorService.getActiveConnections())));
            data.put("recentConnections", new JsonArray(JsonUtil.toJson(trafficMonitorService.getRecentConnections())));
            data.put("logs", new JsonArray(JsonUtil.toJson(trafficMonitorService.getConnectionLogs())));

            JsonObject response = new JsonObject();
            response.put("success", true);
            response.put("data", data);
            ctx.response()
                    .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                    .end(response.encodePrettily());
        });

        // 清除指定应用的流量统计
        router.post(JpcConstants.API_BASE_PATH + "/traffic/clear/:appName").handler(ctx -> {
            trafficMonitorService.clearAppTrafficStats(ctx.pathParam("appName"));
            JsonObject response = new JsonObject();
            response.put("success", true);
            ctx.response()
                    .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                    .end(response.encodePrettily());
        });

        // 清除所有流量统计
        router.post(JpcConstants.API_BASE_PATH + "/traffic/clear").handler(ctx -> {
            trafficMonitorService.clearAllTrafficStats();
            trafficMonitorService.clearConnections();
            JsonObject response = new JsonObject();
            response.put("success", true);
            ctx.response()
                    .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                    .end(response.encodePrettily());
        });

        // 健康检查
        router.get(JpcConstants.API_BASE_PATH + "/health").handler(ctx -> {
            JsonObject response = new JsonObject();
            response.put("success", true);
            response.put("status", "UP");
            ctx.response()
                    .putHeader("content-type", JpcConstants.CONTENT_TYPE_JSON)
                    .end(response.encodePrettily());
        });
    }

    /**
     * 统一的失败响应 JSON。不能用字符串拼接构造：消息里出现引号或换行会产生非法 JSON。
     */
    private static String errorJson(String message) {
        return new JsonObject()
                .put("success", false)
                .put("message", message == null ? "" : message)
                .encode();
    }

    /**
     * 把指定路径 302 到 /jpc/
     */
    private static void redirectToWebRoot(Router router, String fromPath) {
        router.route(fromPath).handler(ctx -> {
            ctx.response()
                    .putHeader("Location", JpcConstants.WEB_BASE_PATH + "/")
                    .setStatusCode(302)
                    .end();
        });
    }

    /**
     * 读取前端入口页（classpath:web/index.html）。未构建前端时返回 null。
     */
    private static byte[] loadWebIndexHtml() {
        try (InputStream in = WebServer.class.getResourceAsStream("/web/index.html")) {
            return in == null ? null : in.readAllBytes();
        } catch (IOException e) {
            logger.warn("读取前端入口页失败", e);
            return null;
        }
    }

    /**
     * 测试代理连接
     */
    private Future<Map<String, Object>> testProxyConnection(ProxyServerConfig proxyConfig, String testAddress) {
        return vertx.executeBlocking(() -> {
            try {
                long startTime = System.currentTimeMillis();
                // 使用 ProxyClient 进行测试
                com.tony.jpc.core.proxy.ProxyClient proxyClient = new com.tony.jpc.core.proxy.ProxyClient(proxyConfig);
                // 解析测试地址
                java.net.URL url = new java.net.URL(testAddress);
                String host = url.getHost();
                int port = url.getPort() != -1 ? url.getPort() : (url.getProtocol().equals("https") ? 443 : 80);

                // 尝试通过代理连接
                java.util.concurrent.CompletableFuture<io.netty.channel.Channel> future = proxyClient.connect(host, port);
                io.netty.channel.Channel channel = future.get(proxyConfig.getConnectTimeout(), java.util.concurrent.TimeUnit.MILLISECONDS);

                long responseTime = System.currentTimeMillis() - startTime;

                // 关闭连接
                channel.close();
                proxyClient.shutdown();

                Map<String, Object> result = new HashMap<>();
                result.put("responseTime", responseTime);
                result.put("testAddress", testAddress);
                result.put("proxyServer", proxyConfig.getHost() + ":" + proxyConfig.getPort());
                result.put("protocol", proxyConfig.getProtocol());
                return result;
            } catch (Exception e) {
                logger.error("代理测试失败", e);
                // 创建带有详细中文错误信息的异常
                String errorMessage = getDetailedErrorMessage(e, proxyConfig);
                throw new RuntimeException(errorMessage, e);
            }
        }, false);
    }

    /**
     * 获取详细的中文错误信息
     */
    private String getDetailedErrorMessage(Exception e, ProxyServerConfig proxyConfig) {
        String originalMessage = e.getMessage();
        Throwable cause = e.getCause();
        
        // 检查是否是连接被拒绝的错误
        if (e instanceof java.net.ConnectException || 
            (cause != null && cause instanceof java.net.ConnectException)) {
            return "无法连接到代理服务器 " + proxyConfig.getHost() + ":" + proxyConfig.getPort() + "。\n" +
                   "请检查您的网络连接，并确保代理服务器地址和端口正确。\n" +
                   "此外，该错误可能表示代理服务器已关闭。";
        }
        
        // 检查是否是超时错误
        if (e instanceof java.util.concurrent.TimeoutException || 
            (cause != null && cause instanceof java.util.concurrent.TimeoutException)) {
            return "连接代理服务器 " + proxyConfig.getHost() + ":" + proxyConfig.getPort() + " 超时。\n" +
                   "请检查网络连接是否正常，或尝试增加连接超时时间。";
        }
        
        // 检查是否是未知主机错误
        if (e instanceof java.net.UnknownHostException || 
            (cause != null && cause instanceof java.net.UnknownHostException)) {
            return "无法解析代理服务器主机名 " + proxyConfig.getHost() + "。\n" +
                   "请检查主机地址是否正确，或确认DNS解析是否正常。";
        }
        
        // 检查是否是SSL/TLS相关错误
        if (e.getMessage() != null && (e.getMessage().contains("SSL") || e.getMessage().contains("TLS"))) {
            return "与代理服务器 " + proxyConfig.getHost() + ":" + proxyConfig.getPort() + " 建立安全连接时出错。\n" +
                   "请检查代理服务器的SSL/TLS配置是否正确。";
        }
        
        // 检查是否是认证失败错误
        if (e.getMessage() != null && (e.getMessage().contains("auth") || e.getMessage().contains("Auth") || 
                                     e.getMessage().contains("authentication") || e.getMessage().contains("Authentication"))) {
            return "代理服务器 " + proxyConfig.getHost() + ":" + proxyConfig.getPort() + " 认证失败。\n" +
                   "请检查用户名和密码是否正确。";
        }
        
        // 默认错误消息
        return "代理测试失败: " + (originalMessage != null ? originalMessage : e.getClass().getSimpleName()) + "\n" +
               "请检查代理服务器配置和网络连接。";
    }
}
