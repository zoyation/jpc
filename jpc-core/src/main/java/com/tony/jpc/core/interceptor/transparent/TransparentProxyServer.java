package com.tony.jpc.core.interceptor.transparent;

import com.tony.jpc.common.model.ProxyRule;
import com.tony.jpc.common.model.ProxyServerConfig;
import com.tony.jpc.core.interceptor.RuleMatcher;
import com.tony.jpc.core.proxy.ProxyClient;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 本地透明代理服务端：接收被防火墙（REDIRECT / divert-to）重定向过来的连接，
 * 解析原始目标与发起进程，按规则决策后经上游代理或直连转发。
 */
public class TransparentProxyServer {

    private static final Logger logger = LoggerFactory.getLogger(TransparentProxyServer.class);

    private final int port;
    private final RuleMatcher ruleMatcher;
    private final List<ProxyServerConfig> proxyServers;
    private final OriginalDstResolver dstResolver;
    private final ProcessIdentityResolver processResolver;

    private final Map<String, ProxyClient> proxyClients = new ConcurrentHashMap<>();

    private EventLoopGroup bossGroup;
    private EventLoopGroup workerGroup;
    private Channel serverChannel;
    private volatile boolean running;

    public TransparentProxyServer(int port, RuleMatcher ruleMatcher, List<ProxyServerConfig> proxyServers,
                                  OriginalDstResolver dstResolver, ProcessIdentityResolver processResolver) {
        this.port = port;
        this.ruleMatcher = ruleMatcher;
        this.proxyServers = proxyServers;
        this.dstResolver = dstResolver;
        this.processResolver = processResolver;
    }

    public void start() {
        if (running) {
            return;
        }
        bossGroup = new NioEventLoopGroup(1);
        workerGroup = new NioEventLoopGroup();
        try {
            ServerBootstrap bootstrap = new ServerBootstrap()
                    .group(bossGroup, workerGroup)
                    .channel(NioServerSocketChannel.class)
                    .childHandler(new ChannelInitializer<SocketChannel>() {
                        @Override
                        protected void initChannel(SocketChannel ch) {
                            InetSocketAddress original = dstResolver.resolve(ch);
                            if (original == null) {
                                logger.warn("无法解析原始目标，关闭连接: {}", ch.remoteAddress());
                                ch.close();
                                return;
                            }
                            ProcessIdentity identity = processResolver.resolve(ch.remoteAddress(), original);
                            ch.pipeline().addLast(new TransparentRelayHandler(
                                    TransparentProxyServer.this, ch, original, identity));
                        }
                    })
                    .option(ChannelOption.SO_BACKLOG, 128);

            serverChannel = bootstrap.bind(port).sync().channel();
            running = true;
            logger.info("本地透明代理服务已启动，监听端口: {}", port);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("启动本地透明代理服务被中断", e);
        } catch (Exception e) {
            throw new RuntimeException("启动本地透明代理服务失败", e);
        }
    }

    public void stop() {
        if (!running) {
            return;
        }
        running = false;
        if (serverChannel != null) {
            serverChannel.close();
        }
        if (bossGroup != null) {
            bossGroup.shutdownGracefully();
        }
        if (workerGroup != null) {
            workerGroup.shutdownGracefully();
        }
        proxyClients.values().forEach(ProxyClient::shutdown);
        proxyClients.clear();
        logger.info("本地透明代理服务已停止");
    }

    public boolean isRunning() {
        return running;
    }

    /** 规则决策：先综合匹配（应用+目标），再退化为仅按目标匹配 */
    ProxyRule matchRule(String appName, String appPath, String url, String host, int port) {
        ProxyRule rule = ruleMatcher.match(appName, appPath, url, host, port);
        if (rule == null) {
            rule = ruleMatcher.matchByTargetHost(host, port);
        }
        return rule;
    }

    List<ProxyServerConfig> getProxyServers() {
        return proxyServers;
    }

    /** 按代理地址共享 ProxyClient 连接池，避免每条连接都新建连接池 */
    ProxyClient getProxyClient(ProxyServerConfig proxy) {
        String key = proxy.getHost() + ":" + proxy.getPort();
        return proxyClients.computeIfAbsent(key, k -> new ProxyClient(proxy));
    }
}
