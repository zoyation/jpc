package com.tony.jpc.core.interceptor;

import com.tony.jpc.common.model.ProxyRule;
import com.tony.jpc.common.model.ProxyServerConfig;
import com.tony.jpc.core.interceptor.transparent.OriginalDstResolver;
import com.tony.jpc.core.interceptor.transparent.ProcessIdentityResolver;
import com.tony.jpc.core.interceptor.transparent.TransparentProxyServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.List;

/**
 * 基于"本地透明代理"的跨平台拦截器抽象基类。
 * <p>
 * 平台子类只负责：root 检查、安装/清除防火墙重定向规则、创建原始目标与进程解析器；
 * 规则匹配、上游转发、流量统计等通用逻辑由 {@link TransparentProxyServer} 承担。
 */
public abstract class AbstractTransparentInterceptor implements NetworkInterceptor {

    private static final Logger logger = LoggerFactory.getLogger(AbstractTransparentInterceptor.class);

    protected final List<ProxyServerConfig> proxyServers;
    protected final RuleMatcher ruleMatcher = new RuleMatcher();
    protected final int proxyPort;

    protected volatile List<ProxyRule> rules;
    protected volatile boolean running = false;

    private TransparentProxyServer proxyServer;

    protected AbstractTransparentInterceptor(List<ProxyRule> rules, List<ProxyServerConfig> proxyServers,
                                             int proxyPort) {
        this.rules = rules;
        this.proxyServers = proxyServers;
        this.proxyPort = proxyPort;
    }

    @Override
    public void start() {
        if (running) {
            logger.warn("{} 拦截器已经在运行", getType());
            return;
        }
        try {
            checkRootPermission();
            ruleMatcher.updateRules(rules);

            TransparentProxyServer server = new TransparentProxyServer(
                    proxyPort, ruleMatcher, proxyServers, createOriginalDstResolver(), createProcessResolver());
            server.start();
            this.proxyServer = server;

            try {
                installRedirectRules();
            } catch (Exception e) {
                server.stop();
                this.proxyServer = null;
                throw e;
            }
            running = true;
            logger.info("{} 拦截器已启动（本地透明代理端口 {}）", getType(), proxyPort);
        } catch (Exception e) {
            logger.error("启动 {} 拦截器失败", getType(), e);
            throw new RuntimeException("启动 " + getType() + " 拦截器失败", e);
        }
    }

    @Override
    public void stop() {
        if (!running) {
            return;
        }
        try {
            clearRedirectRules();
        } catch (Exception e) {
            logger.error("清除 {} 重定向规则失败", getType(), e);
        }
        if (proxyServer != null) {
            proxyServer.stop();
            proxyServer = null;
        }
        running = false;
        logger.info("{} 拦截器已停止", getType());
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public void updateRules(List<ProxyRule> rules) {
        this.rules = rules;
        ruleMatcher.updateRules(rules);
        if (running) {
            try {
                clearRedirectRules();
                installRedirectRules();
                logger.info("{} 规则已热更新，共 {} 条", getType(), rules == null ? 0 : rules.size());
            } catch (IOException e) {
                logger.error("{} 规则热更新失败", getType(), e);
            }
        }
    }

    /** 检查运行权限（Linux/macOS 均需 root） */
    protected abstract void checkRootPermission() throws IOException;

    /** 安装系统防火墙重定向规则，把目标流量导向本地 proxyPort */
    protected abstract void installRedirectRules() throws IOException;

    /** 清除本拦截器安装的重定向规则 */
    protected abstract void clearRedirectRules() throws IOException;

    /** 创建原始目标解析器 */
    protected abstract OriginalDstResolver createOriginalDstResolver();

    /** 创建进程识别解析器 */
    protected abstract ProcessIdentityResolver createProcessResolver();

    /** 执行 shell 命令（平台实现复用） */
    protected void executeCommand(String command) throws IOException {
        logger.debug("执行命令: {}", command);
        ProcessBuilder pb = new ProcessBuilder("sh", "-c", command);
        pb.redirectErrorStream(true);
        Process process = pb.start();
        try {
            int exitCode = process.waitFor();
            String output = new String(process.getInputStream().readAllBytes());
            if (exitCode != 0) {
                throw new IOException("命令执行失败(" + exitCode + "): " + command + " -> " + output.trim());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("命令执行被中断: " + command, e);
        }
    }

    /** 读取当前进程 UID（用于排除自身流量，避免代理连接被再次拦截） */
    protected String currentUid() throws IOException {
        Process process = new ProcessBuilder("id", "-u").start();
        try (java.io.BufferedReader reader = new java.io.BufferedReader(
                new java.io.InputStreamReader(process.getInputStream()))) {
            return reader.readLine().trim();
        }
    }
}
