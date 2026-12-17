package com.tony.jpc.core.interceptor.transparent;

import com.tony.jpc.common.model.ConnectionInfo;
import com.tony.jpc.common.model.ProxyRule;
import com.tony.jpc.common.model.ProxyServerConfig;
import com.tony.jpc.core.handler.ConnectionTracker;
import com.tony.jpc.core.handler.TrafficRecorder;
import com.tony.jpc.core.interceptor.ProxyRuleSelector;
import com.tony.jpc.core.proxy.ProxyClient;
import io.netty.bootstrap.Bootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 本地透明代理连接 handler：在首个请求包到达后完成规则决策，
 * 再把本地客户端与上游（代理或直连目标）双向桥接，并记录流量与连接统计。
 */
public class TransparentRelayHandler extends ChannelInboundHandlerAdapter {

    private static final Logger logger = LoggerFactory.getLogger(TransparentRelayHandler.class);

    private final TransparentProxyServer server;
    private final Channel localChannel;
    private final InetSocketAddress originalDst;
    private final ProcessIdentity identity;

    private final ByteArrayOutputStream pending = new ByteArrayOutputStream();
    private final AtomicBoolean decided = new AtomicBoolean(false);
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private volatile Channel upstreamChannel;
    private volatile ConnectionInfo connection;
    private volatile String appName = "unknown";

    public TransparentRelayHandler(TransparentProxyServer server, Channel localChannel,
                                   InetSocketAddress originalDst, ProcessIdentity identity) {
        this.server = server;
        this.localChannel = localChannel;
        this.originalDst = originalDst;
        this.identity = identity;
        this.appName = identity != null && identity.getName() != null
                ? identity.getName() : "unknown";
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) {
        if (!(msg instanceof ByteBuf)) {
            ctx.fireChannelRead(msg);
            return;
        }
        ByteBuf buf = (ByteBuf) msg;
        try {
            if (decided.compareAndSet(false, true)) {
                byte[] first = new byte[buf.readableBytes()];
                buf.getBytes(buf.readerIndex(), first);
                pending.write(first, 0, first.length);
                decide(DomainExtractor.extract(buf));
            } else {
                forward(buf);
            }
        } finally {
            buf.release();
        }
    }

    /** 依据规则决定走代理、直连或阻断，并发起上游连接 */
    private void decide(String domain) {
        String host = originalDst.getAddress().getHostAddress();
        int port = originalDst.getPort();
        String appPath = identity == null ? null : identity.getPath();
        String url = domain != null ? "https://" + domain : null;

        ProxyRule rule = server.matchRule(appName, appPath, url, host, port);
        String action = rule == null ? null : rule.getAction();
        String ruleProtocol = rule == null ? null : rule.getProtocol();
        ProxyServerConfig proxy = ProxyRuleSelector.findProxyServer(rule, server.getProxyServers());

        if (rule != null && "BLOCK".equalsIgnoreCase(action)) {
            logger.info("规则阻断：{} -> {}:{} 命中规则[{}]", appName, host, port,
                    ProxyRuleSelector.ruleLabel(rule));
            closeAll();
            return;
        }

        boolean direct = rule == null || proxy == null
                || "DIRECT".equalsIgnoreCase(action) || "DIRECT".equalsIgnoreCase(ruleProtocol);

        connection = ConnectionTracker.open(appName, host + ":" + port,
                ProxyRuleSelector.ruleLabel(rule),
                direct ? "direct" : proxy.getHost() + ":" + proxy.getPort(),
                direct ? "DIRECT" : proxy.getProtocol());
        TrafficRecorder.recordRequest(appName);
        TrafficRecorder.incrementConnections(appName);

        if (direct) {
            connectDirect(host, port);
        } else {
            connectViaProxy(proxy, host, port);
        }
    }

    private void connectDirect(String host, int port) {
        EventLoopGroup group = localChannel.eventLoop();
        Bootstrap bootstrap = new Bootstrap()
                .group(group)
                .channel(NioSocketChannel.class)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 10000)
                .handler(new ChannelInitializer<SocketChannel>() {
                    @Override
                    protected void initChannel(SocketChannel ch) {
                        ch.pipeline().addLast(new UpstreamHandler(localChannel, connection, appName));
                    }
                });
        bootstrap.connect(host, port).addListener((ChannelFutureListener) future -> {
            if (future.isSuccess()) {
                onUpstreamReady(future.channel());
            } else {
                fail(future.cause().getMessage());
            }
        });
    }

    private void connectViaProxy(ProxyServerConfig proxy, String host, int port) {
        ProxyClient client = server.getProxyClient(proxy);
        client.connect(host, port).thenAccept(ch -> localChannel.eventLoop().execute(() -> {
            ch.pipeline().addLast(new UpstreamHandler(localChannel, connection, appName));
            onUpstreamReady(ch);
        })).exceptionally(ex -> {
            localChannel.eventLoop().execute(() -> fail(ex.getMessage()));
            return null;
        });
    }

    private void onUpstreamReady(Channel upstream) {
        if (closed.get()) {
            upstream.close();
            return;
        }
        this.upstreamChannel = upstream;
        ConnectionTracker.markActive(connection.getId());
        byte[] data = pending.toByteArray();
        pending.reset();
        if (data.length > 0) {
            ConnectionTracker.addSent(connection.getId(), data.length);
            TrafficRecorder.recordTraffic(appName, data.length, 0);
            upstream.writeAndFlush(Unpooled.wrappedBuffer(data));
        }
    }

    private void forward(ByteBuf buf) {
        Channel upstream = upstreamChannel;
        if (upstream == null || !upstream.isActive()) {
            byte[] data = new byte[buf.readableBytes()];
            buf.getBytes(buf.readerIndex(), data);
            pending.write(data, 0, data.length);
            return;
        }
        int bytes = buf.readableBytes();
        if (connection != null) {
            ConnectionTracker.addSent(connection.getId(), bytes);
        }
        TrafficRecorder.recordTraffic(appName, bytes, 0);
        upstream.writeAndFlush(buf.retain());
    }

    private void fail(String reason) {
        logger.warn("透明代理上游连接失败: {} -> {}, 原因: {}", appName, originalDst, reason);
        if (connection != null) {
            ConnectionTracker.markFailed(connection.getId(), reason);
        }
        closeAll();
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) {
        closeAll();
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        logger.warn("透明代理本地连接异常: {} -> {}", appName, originalDst, cause);
        closeAll();
    }

    /** 关闭两侧连接并终结统计，幂等 */
    private void closeAll() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        Channel upstream = upstreamChannel;
        if (upstream != null) {
            upstream.close();
        }
        localChannel.close();
        if (connection != null) {
            ConnectionTracker.close(connection.getId());
        }
        TrafficRecorder.decrementConnections(appName);
    }

    /** 上游 → 本地 的回传 handler，记录下载流量 */
    private static class UpstreamHandler extends ChannelInboundHandlerAdapter {
        private final Channel local;
        private final ConnectionInfo connection;
        private final String appName;

        UpstreamHandler(Channel local, ConnectionInfo connection, String appName) {
            this.local = local;
            this.connection = connection;
            this.appName = appName;
        }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            if (!(msg instanceof ByteBuf)) {
                ctx.fireChannelRead(msg);
                return;
            }
            ByteBuf buf = (ByteBuf) msg;
            try {
                int bytes = buf.readableBytes();
                if (connection != null) {
                    ConnectionTracker.addReceived(connection.getId(), bytes);
                }
                TrafficRecorder.recordTraffic(appName, 0, bytes);
                local.writeAndFlush(buf.retain());
            } finally {
                buf.release();
            }
        }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) {
            local.close();
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
            logger.debug("上游连接异常", cause);
            local.close();
        }
    }
}
