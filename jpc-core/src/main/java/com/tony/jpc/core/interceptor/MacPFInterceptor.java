package com.tony.jpc.core.interceptor;

import com.tony.jpc.common.model.ProxyRule;
import com.tony.jpc.common.model.ProxyServerConfig;
import com.tony.jpc.core.interceptor.transparent.MacOriginalDstResolver;
import com.tony.jpc.core.interceptor.transparent.MacProcessIdentityResolver;
import com.tony.jpc.core.interceptor.transparent.OriginalDstResolver;
import com.tony.jpc.core.interceptor.transparent.ProcessIdentityResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * macOS PF (Packet Filter) 拦截器。
 *
 * 用 PF 的 divert-to 把本机发出的 TCP 流量转到本地透明代理端口，原目标由 getsockname() 取得。
 * 需要 root 权限；仅处理 TCP。规则下发前备份 pf.conf，停止时恢复。
 */
public class MacPFInterceptor extends AbstractTransparentInterceptor {

    private static final Logger logger = LoggerFactory.getLogger(MacPFInterceptor.class);

    private static final String PF_BACKUP = "/etc/pf.conf.jpc.backup";
    private static final String PF_CONFIG = "/tmp/pf_jpc.conf";

    public MacPFInterceptor(List<ProxyRule> rules, List<ProxyServerConfig> proxyServers, int proxyPort) {
        super(rules, proxyServers, proxyPort);
    }

    @Override
    protected void checkRootPermission() throws IOException {
        if (!"0".equals(currentUid())) {
            throw new SecurityException("需要 root 权限才能配置 PF 透明代理");
        }
    }

    @Override
    protected void installRedirectRules() throws IOException {
        // 启用 PF（已启用时命令返回非 0，忽略）
        executeCommand("pfctl -e 2>/dev/null || true");
        backupPfConfig();

        Files.write(Paths.get(PF_CONFIG), buildPfRules(proxyPort, proxyServers).getBytes(StandardCharsets.UTF_8));
        executeCommand("pfctl -f " + PF_CONFIG);
        logger.info("PF divert-to 规则已安装（TCP -> 127.0.0.1:{}）", proxyPort);
    }

    /** 生成 PF divert-to 规则（静态便于单测） */
    public static String buildPfRules(int proxyPort, List<ProxyServerConfig> proxyServers) {
        StringBuilder rules = new StringBuilder();
        rules.append("# JPC transparent proxy rules\n");
        rules.append("set skip on lo0\n");
        if (proxyServers != null) {
            for (ProxyServerConfig server : proxyServers) {
                if (server.getEnabled() && server.isValid() && server.getHost() != null) {
                    rules.append("pass out quick proto tcp from any to ")
                            .append(server.getHost())
                            .append(" port ").append(server.getPort())
                            .append("\n");
                }
            }
        }
        // divert-to 保留原始目标（rdr 会改写目标，故不用）
        rules.append("pass out proto tcp from any to any divert-to 127.0.0.1 port ")
                .append(proxyPort).append("\n");
        return rules.toString();
    }

    @Override
    protected void clearRedirectRules() throws IOException {
        Path backup = Paths.get(PF_BACKUP);
        String target = Files.exists(backup) ? PF_BACKUP : "/etc/pf.conf";
        executeCommand("pfctl -f " + target + " 2>/dev/null || true");
        Files.deleteIfExists(Paths.get(PF_CONFIG));
    }

    private void backupPfConfig() throws IOException {
        Path backup = Paths.get(PF_BACKUP);
        Path source = Paths.get("/etc/pf.conf");
        if (!Files.exists(backup) && Files.exists(source)) {
            Files.copy(source, backup);
        }
    }

    @Override
    protected OriginalDstResolver createOriginalDstResolver() {
        return new MacOriginalDstResolver();
    }

    @Override
    protected ProcessIdentityResolver createProcessResolver() {
        return new MacProcessIdentityResolver();
    }

    @Override
    public String getType() {
        return "macOS PF";
    }

    @Override
    public String getSupportedOS() {
        return "mac";
    }
}
