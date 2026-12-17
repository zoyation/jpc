package com.tony.jpc.core.test;

import com.tony.jpc.common.model.ProxyRule;
import com.tony.jpc.common.model.ProxyServerConfig;
import com.tony.jpc.core.interceptor.LinuxNetfilterInterceptor;
import com.tony.jpc.core.interceptor.MacPFInterceptor;
import com.tony.jpc.core.interceptor.ProxyRuleSelector;
import com.tony.jpc.core.interceptor.RuleMatcher;
import com.tony.jpc.core.interceptor.transparent.DomainExtractor;
import com.tony.jpc.core.interceptor.transparent.JnaSockUtil;
import io.netty.buffer.Unpooled;

import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

/**
 * 本地透明代理纯逻辑验证（无需 root / native / 真实网络）。
 * 与项目现有测试一致，使用 main 方法直接运行。
 */
public class TransparentProxyLogicTest {

    private static int passed = 0;

    public static void main(String[] args) {
        testProxyServerSelection();
        testRuleLabelAndBypass();
        testRuleMatching();
        testDomainExtraction();
        testSockaddrParsing();
        testFirewallRuleGeneration();
        System.out.println("全部通过：" + passed + " 项断言");
    }

    private static void testProxyServerSelection() {
        ProxyServerConfig p0 = proxy("1.1.1.1", 1080, true);
        ProxyServerConfig p1 = proxy("2.2.2.2", 2080, false);
        List<ProxyServerConfig> servers = Arrays.asList(p0, p1);

        check("按索引选代理", ProxyRuleSelector.findProxyServer(
                ProxyRule.builder().proxyServerIndex(0).build(), servers) == p0);
        check("索引无效回退首个启用", ProxyRuleSelector.findProxyServer(
                ProxyRule.builder().proxyServerIndex(1).build(), servers) == p0);
        check("兼容 proxyServerId", ProxyRuleSelector.findProxyServer(
                ProxyRule.builder().proxyServerIndex(-1).proxyServerId("2.2.2.2:2080").build(), servers) == p1);
        check("回环判断", ProxyRuleSelector.isProxyServerAddress("1.1.1.1", 1080, servers));
        check("非回环", !ProxyRuleSelector.isProxyServerAddress("9.9.9.9", 1080, servers));
        check("系统端口放行", ProxyRuleSelector.isBypassPort(53));
        check("普通端口不放行", !ProxyRuleSelector.isBypassPort(8000));
    }

    private static void testRuleLabelAndBypass() {
        check("规则标签优先描述", "描述".equals(ProxyRuleSelector.ruleLabel(
                ProxyRule.builder().description("描述").appName("a.exe").build())));
        check("规则标签回退应用名", "a.exe".equals(ProxyRuleSelector.ruleLabel(
                ProxyRule.builder().appName("a.exe").build())));
        check("空规则标签", "未匹配".equals(ProxyRuleSelector.ruleLabel(null)));
    }

    private static void testRuleMatching() {
        RuleMatcher matcher = new RuleMatcher();
        ProxyRule rule = ProxyRule.builder()
                .appName("msedge.exe").targetHosts("192.168.1.0/24").targetPorts("8000")
                .enabled(true).build();
        matcher.updateRules(Arrays.asList(rule));
        check("CIDR+端口命中", matcher.match("msedge.exe", null, null, "192.168.1.34", 8000) == rule);
        check("端口不符不命中", matcher.match("msedge.exe", null, null, "192.168.1.34", 9999) == null);
        check("应用不符不命中", matcher.match("chrome.exe", null, null, "192.168.1.34", 8000) == null);
        check("仅按目标匹配", matcher.matchByTargetHost("192.168.1.34", 8000) == rule);
    }

    private static void testDomainExtraction() {
        check("HTTP CONNECT 域名", "example.com".equals(DomainExtractor.extract(
                Unpooled.wrappedBuffer("CONNECT example.com:443 HTTP/1.1\r\n\r\n"
                        .getBytes(StandardCharsets.ISO_8859_1)))));
        check("HTTP Host 域名", "www.test.com".equals(DomainExtractor.extract(
                Unpooled.wrappedBuffer("GET / HTTP/1.1\r\nHost: www.test.com:80\r\n\r\n"
                        .getBytes(StandardCharsets.ISO_8859_1)))));
        check("TLS SNI 域名", "test.com".equals(DomainExtractor.extract(
                Unpooled.wrappedBuffer(buildClientHello("test.com")))));
    }

    private static void testSockaddrParsing() {
        JnaSockUtil.SockaddrIn addr = new JnaSockUtil.SockaddrIn();
        addr.sin_family = 2;
        addr.sin_port = (short) 0x401F;   // 小端存储 -> 网络字节序 1F 40 = 8000
        addr.sin_addr = 0x2201A8C0;      // 小端存储 -> C0 A8 01 22 = 192.168.1.34
        InetSocketAddress parsed = JnaSockUtil.toAddress(addr);
        check("sockaddr 解析", parsed != null && "192.168.1.34".equals(parsed.getAddress().getHostAddress())
                && parsed.getPort() == 8000);
    }

    private static void testFirewallRuleGeneration() {
        ProxyServerConfig proxy = proxy("1.2.3.4", 1080, true);
        List<String> commands = LinuxNetfilterInterceptor.buildRedirectCommands(
                "JPC_OUTPUT", "0", 8888, Arrays.asList(proxy));
        String joined = String.join("\n", commands);
        check("iptables REDIRECT", joined.contains("REDIRECT --to-port 8888"));
        check("排除本机 UID", joined.contains("--uid-owner 0 -j RETURN"));
        check("排除代理地址", joined.contains("-d 1.2.3.4/32 --dport 1080 -j RETURN"));

        String pf = MacPFInterceptor.buildPfRules(8888, Arrays.asList(proxy));
        check("PF divert-to", pf.contains("divert-to 127.0.0.1 port 8888"));
        check("PF 跳过回环", pf.contains("set skip on lo0"));
        check("PF 排除代理", pf.contains("to 1.2.3.4 port 1080"));
    }

    /** 构造一个带 SNI 的最小 TLS ClientHello */
    private static byte[] buildClientHello(String host) {
        byte[] hostBytes = host.getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream ext = new ByteArrayOutputStream();
        ext.write(0); ext.write(0);                       // server_name 扩展类型
        ext.write(0); ext.write(hostBytes.length + 5);    // 扩展长度
        ext.write(0); ext.write(hostBytes.length + 3);    // 列表长度
        ext.write(0);                                     // host_name 类型
        ext.write(0); ext.write(hostBytes.length);        // 名称长度
        ext.write(hostBytes, 0, hostBytes.length);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x16); out.write(0x03); out.write(0x01); // TLS record 头（长度稍后回填）
        out.write(0); out.write(0);
        out.write(0x01); out.write(0); out.write(0); out.write(0); // ClientHello（长度稍后回填）
        out.write(0x03); out.write(0x03);                 // version
        for (int i = 0; i < 32; i++) {                    // random
            out.write(0);
        }
        out.write(0);                                     // session id 长度
        out.write(0); out.write(2); out.write(0); out.write(0x2F); // cipher suites
        out.write(1); out.write(0);                       // compression methods
        byte[] extBytes = ext.toByteArray();
        out.write(0); out.write(extBytes.length);
        out.write(extBytes, 0, extBytes.length);

        byte[] data = out.toByteArray();
        int bodyLen = data.length - 5;
        data[3] = (byte) (bodyLen >> 8);
        data[4] = (byte) bodyLen;
        int handshakeLen = data.length - 9;
        data[6] = (byte) (handshakeLen >> 16);
        data[7] = (byte) (handshakeLen >> 8);
        data[8] = (byte) handshakeLen;
        return data;
    }

    private static ProxyServerConfig proxy(String host, int port, boolean enabled) {
        return ProxyServerConfig.builder().host(host).port(port).protocol("SOCKS5").enabled(enabled).build();
    }

    private static void check(String name, boolean condition) {
        if (!condition) {
            throw new AssertionError("失败：" + name);
        }
        passed++;
        System.out.println("通过：" + name);
    }
}
