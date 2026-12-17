package com.tony.jpc.core.interceptor;

import com.tony.jpc.common.model.ProxyRule;
import com.tony.jpc.common.model.ProxyServerConfig;
import com.tony.jpc.core.interceptor.transparent.LinuxOriginalDstResolver;
import com.tony.jpc.core.interceptor.transparent.LinuxProcessIdentityResolver;
import com.tony.jpc.core.interceptor.transparent.OriginalDstResolver;
import com.tony.jpc.core.interceptor.transparent.ProcessIdentityResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.List;

/**
 * Linux Netfilter/iptables 拦截器。
 *
 * 通过 iptables 在 nat/OUTPUT 链把本机发出的 TCP 流量 REDIRECT 到本地透明代理端口，
 * 由 {@link com.tony.jpc.core.interceptor.transparent.TransparentProxyServer} 完成规则匹配与代理转发。
 * 需要 root 权限。仅处理 TCP。
 */
public class LinuxNetfilterInterceptor extends AbstractTransparentInterceptor {

    private static final Logger logger = LoggerFactory.getLogger(LinuxNetfilterInterceptor.class);

    /** 独立链，避免污染用户已有 OUTPUT 规则 */
    private static final String JPC_CHAIN = "JPC_OUTPUT";

    /** 直接放行的系统服务端口 */
    private static final int[] BYPASS_PORTS = {53, 67, 68, 123, 137, 138, 139, 445, 1900, 5353, 5355};

    public LinuxNetfilterInterceptor(List<ProxyRule> rules, List<ProxyServerConfig> proxyServers, int proxyPort) {
        super(rules, proxyServers, proxyPort);
    }

    @Override
    protected void checkRootPermission() throws IOException {
        if (!"0".equals(currentUid())) {
            throw new SecurityException("需要 root 权限才能配置 iptables 透明代理");
        }
    }

    @Override
    protected void installRedirectRules() throws IOException {
        for (String command : buildRedirectCommands(JPC_CHAIN, currentUid(), proxyPort, proxyServers)) {
            executeCommand(command);
        }
        logger.info("iptables 重定向规则已安装（TCP -> 127.0.0.1:{}）", proxyPort);
    }

    /** 生成 iptables 命令序列（静态便于单测） */
    public static java.util.List<String> buildRedirectCommands(String chain, String uid, int proxyPort,
                                                        List<ProxyServerConfig> proxyServers) {
        java.util.List<String> commands = new java.util.ArrayList<>();
        commands.add("iptables -t nat -N " + chain + " 2>/dev/null || true");
        commands.add("iptables -t nat -F " + chain);
        commands.add("iptables -t nat -C OUTPUT -j " + chain
                + " 2>/dev/null || iptables -t nat -A OUTPUT -j " + chain);
        // 排除本机 UID（代理自身连接），避免递归拦截
        commands.add("iptables -t nat -A " + chain + " -m owner --uid-owner " + uid + " -j RETURN");
        commands.add("iptables -t nat -A " + chain + " -o lo -j RETURN");
        for (int port : BYPASS_PORTS) {
            commands.add("iptables -t nat -A " + chain + " -p tcp --dport " + port + " -j RETURN");
        }
        if (proxyServers != null) {
            for (ProxyServerConfig server : proxyServers) {
                if (server.getEnabled() && server.isValid() && server.getHost() != null) {
                    commands.add("iptables -t nat -A " + chain + " -p tcp -d "
                            + server.getHost() + "/32 --dport " + server.getPort() + " -j RETURN");
                }
            }
        }
        commands.add("iptables -t nat -A " + chain + " -p tcp -j REDIRECT --to-port " + proxyPort);
        return commands;
    }

    @Override
    protected void clearRedirectRules() throws IOException {
        executeCommand("iptables -t nat -D OUTPUT -j " + JPC_CHAIN + " 2>/dev/null || true");
        executeCommand("iptables -t nat -F " + JPC_CHAIN + " 2>/dev/null || true");
        executeCommand("iptables -t nat -X " + JPC_CHAIN + " 2>/dev/null || true");
    }

    @Override
    protected OriginalDstResolver createOriginalDstResolver() {
        return new LinuxOriginalDstResolver();
    }

    @Override
    protected ProcessIdentityResolver createProcessResolver() {
        return new LinuxProcessIdentityResolver();
    }

    @Override
    public String getType() {
        return "Linux Netfilter";
    }

    @Override
    public String getSupportedOS() {
        return "linux";
    }
}
