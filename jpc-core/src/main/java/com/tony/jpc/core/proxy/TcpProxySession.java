package com.tony.jpc.core.proxy;

import com.tony.jpc.common.model.ConnectionInfo;
import com.tony.jpc.common.model.ProxyRule;
import com.tony.jpc.common.model.ProxyServerConfig;
import com.tony.jpc.core.handler.ConnectionTracker;
import com.tony.jpc.core.handler.ProxyHandler;
import com.tony.jpc.core.handler.TrafficRecorder;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import io.netty.util.concurrent.DefaultThreadFactory;

/**
 * 单个被拦截 TCP 连接的代理会话。
 * <p>
 * 由于 WinDivert 在网络层拦截，这里采用"我们充当服务器"的透明代理方式：
 * <ol>
 *   <li>拦截客户端 SYN，回以一个合成的 SYN-ACK，完成与客户端的三次握手；</li>
 *   <li>客户端后续数据不再发往原目标，而是解出 payload 后通过代理连接转发；</li>
 *   <li>代理返回的数据以"原目标服务器"身份注入回客户端，序号/确认号由本类翻译。</li>
 * </ol>
 * 序号翻译要点：
 * <ul>
 *   <li>{@code clientNextSeq}：客户端下一个期望发送的序号，用于确认号（ack）；</li>
 *   <li>{@code serverNextSeq}：注入给客户端的下一个序号，每次注入后递增。</li>
 * </ul>
 */
public class TcpProxySession {

    private static final Logger logger = LoggerFactory.getLogger(TcpProxySession.class);

    /**
     * 注入回客户端的 TCP 分段最大负载长度。
     * 未在 SYN-ACK 中协商 MSS，取保守的 1460（以太网典型 MSS），
     * 大于该长度的响应会被切分为多个分段依次注入。
     */
    private static final int MSS = 1460;

    private final ProxyClient proxyClient;
    private final PacketInjector injector;
    private final InetSocketAddress clientAddr;   // 原客户端 ip:port
    private final InetSocketAddress targetAddr;   // 原目标 ip:port
    private final String targetHost;
    private final int targetPort;
    private final String appName;
    private final Runnable closeCallback;         // 会话结束回调（用于从会话表中移除）
    private final ConnectionInfo connection;      // 实时连接追踪信息

    /** 注入回客户端时使用的网卡索引（取自该连接 SYN 包的出站网卡；WinDivert 要求入站注入必须有效） */
    private final int inboundIfIdx;
    private final int inboundSubIfIdx;

    private final Object lock = new Object();
    private volatile Channel channel;
    private volatile boolean channelReady = false;
    private volatile boolean closed = false;

    /**
     * 客户端是否回过包（ACK 或数据）。三次握手的最后一个 ACK 由系统协议栈自动发出并被拦截到这里，
     * 因此它为 true 即表示客户端接受了合成的 SYN-ACK；一直为 false 说明握手从未完成。
     */
    private volatile boolean clientAcked = false;

    // 序号跟踪（无符号 32 位，存 long）
    private long clientNextSeq;
    private long serverNextSeq;

    // 代理连接未就绪时缓存客户端数据，保证顺序
    private final ByteArrayOutputStream pending = new ByteArrayOutputStream();

    /**
     * 客户端握手超时。客户端 SYN 重传耗尽后是静默放弃（不发 FIN/RST），
     * 没有这层兜底时会话和对应的代理连接会永久泄漏，并占满代理连接池。
     */
    private static final long CLIENT_HANDSHAKE_TIMEOUT_MILLIS = 30_000L;

    private static final ScheduledExecutorService HANDSHAKE_WATCHDOG =
            Executors.newSingleThreadScheduledExecutor(new DefaultThreadFactory("jpc-tcp-handshake-watchdog", true));

    public TcpProxySession(ProxyClient proxyClient, PacketInjector injector,
                           InetSocketAddress clientAddr, InetSocketAddress targetAddr,
                           String targetHost, int targetPort, String appName,
                           Runnable closeCallback, long clientIsNextSeq,
                           int inboundIfIdx, int inboundSubIfIdx,
                           ProxyRule matchedRule, ProxyServerConfig proxyServer) {
        this.proxyClient = proxyClient;
        this.injector = injector;
        this.clientAddr = clientAddr;
        this.targetAddr = targetAddr;
        this.targetHost = targetHost;
        this.targetPort = targetPort;
        this.appName = appName;
        this.closeCallback = closeCallback;
        this.inboundIfIdx = inboundIfIdx;
        this.inboundSubIfIdx = inboundSubIfIdx;
        this.clientNextSeq = clientIsNextSeq & 0xFFFFFFFFL;
        this.serverNextSeq = ThreadLocalRandom.current().nextInt() & 0xFFFFFFFFL;

        // 连接一旦被拦截并交给代理就计为一次请求，不必等到有 payload 经过；
        // 活跃连接数在 close() 中递减（close 保证只执行一次）
        TrafficRecorder.recordRequest(appName);
        TrafficRecorder.incrementConnections(appName);

        // 登记实时连接：状态 CONNECTING，代理握手成功后转 ACTIVE
        this.connection = ConnectionTracker.open(
                appName,
                targetHost + ":" + targetPort,
                ruleLabel(matchedRule),
                proxyServer == null ? null : proxyServer.getHost() + ":" + proxyServer.getPort(),
                proxyServer == null ? null : proxyServer.getProtocol());

        HANDSHAKE_WATCHDOG.schedule(this::onClientHandshakeTimeout,
                CLIENT_HANDSHAKE_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);

        // 异步建立代理连接
        proxyClient.connect(targetHost, targetPort)
                .thenAccept(this::onChannelReady)
                .exceptionally(ex -> {
                    onConnectFailed(ex);
                    return null;
                });
    }

    /**
     * 代理连接建立成功（Netty 事件循环线程回调）。
     */
    private void onChannelReady(Channel ch) {
        if (closed) {
            ch.close();
            return;
        }
        this.channel = ch;

        // 代理握手完成，连接已建立
        ConnectionTracker.markActive(connection.getId());

        // 记录下载流量的处理器，先于响应注入处理器
        ch.pipeline().addLast(new ProxyHandler(targetHost, targetPort, appName, connection));
        ch.pipeline().addLast(new ProxyDataForwarder(this));

        synchronized (lock) {
            channelReady = true;
            flushPendingLocked();
        }
    }

    private void onConnectFailed(Throwable ex) {
        logger.error("TCP 代理连接失败: {} -> {}:{}", clientAddr, targetHost, targetPort, ex);
        String reason = ex == null ? "未知原因" : (ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
        ConnectionTracker.markFailed(connection.getId(), reason);
        // 向客户端注入 RST，告知连接不可用
        injectToClient(serverNextSeq, clientNextSeq, PacketInjector.TCP_RST | PacketInjector.TCP_ACK, new byte[0]);
        close();
    }

    /**
     * 以"原目标服务器"的身份向客户端注入一个 TCP 段。
     */
    private void injectToClient(long seq, long ack, int tcpFlags, byte[] payload) {
        injector.injectTcp(targetAddr, clientAddr, seq, ack, tcpFlags, payload, inboundIfIdx, inboundSubIfIdx);
    }

    /**
     * 握手看门狗：客户端始终没有回包，说明合成的 SYN-ACK 没被接受，客户端连接实际上不可用。
     * 尽力回一个 RST，并关闭会话释放代理连接。
     */
    private void onClientHandshakeTimeout() {
        if (clientAcked || closed) {
            return;
        }
        logger.warn("客户端在 {} ms 内未完成握手，关闭代理会话: {} -> {}:{}",
                CLIENT_HANDSHAKE_TIMEOUT_MILLIS, clientAddr, targetHost, targetPort);
        ConnectionTracker.markFailed(connection.getId(), "客户端握手超时");
        injectToClient(serverNextSeq, clientNextSeq, PacketInjector.TCP_RST | PacketInjector.TCP_ACK, new byte[0]);
        close();
    }

    /**
     * 收到客户端 SYN（seq = client_isn）。由构造器外的拦截线程决定序号，
     * 这里已在构造时初始化 clientNextSeq = client_isn + 1。
     * 该方法向客户端回 SYN-ACK。
     */
    public void replySynAck() {
        // SYN-ACK：seq = server_isn（serverNextSeq - 1），ack = client_isn + 1（clientNextSeq）
        long seq = (serverNextSeq - 1) & 0xFFFFFFFFL;
        injectToClient(seq, clientNextSeq, PacketInjector.TCP_SYN | PacketInjector.TCP_ACK, new byte[0]);
    }

    /**
     * 收到客户端数据（seq、ack、payload）。做去重后通过代理发送。
     */
    public void onClientData(long seq, long ack, byte[] payload) {
        if (closed || payload == null || payload.length == 0) {
            return;
        }
        clientAcked = true;
        seq &= 0xFFFFFFFFL;
        synchronized (lock) {
            // 无符号比较：seq < clientNextSeq 视为重传，忽略
            if ((int) (seq - clientNextSeq) < 0) {
                return;
            }
            clientNextSeq = (seq + payload.length) & 0xFFFFFFFFL;
            sendToProxyLocked(payload);
        }
    }

    /**
     * 收到客户端纯 ACK（无数据）。MITM 模式下直接丢弃。
     */
    public void onClientAck() {
        // 客户端对合成 SYN-ACK / 注入数据的确认，无需处理；记下"客户端已回包"即可
        clientAcked = true;
    }

    /**
     * 收到客户端 FIN。向客户端回 FIN-ACK 并关闭代理连接。
     * <p>
     * 确认号用 {@code clientNextSeq + 1}：FIN 占用一个序号，
     * 且可能和最后一个数据分段在同一个包里（此时数据已先经 onClientData 推进了 clientNextSeq）。
     */
    public void onClientFin() {
        if (closed) {
            return;
        }
        long seq;
        long ack;
        synchronized (lock) {
            seq = serverNextSeq;
            ack = (clientNextSeq + 1) & 0xFFFFFFFFL;
        }
        injectToClient(seq, ack, PacketInjector.TCP_FIN | PacketInjector.TCP_ACK, new byte[0]);
        close();
    }

    /**
     * 收到客户端 RST。直接关闭代理连接。
     */
    public void onClientRst() {
        close();
    }

    /**
     * 代理返回数据（由 ProxyDataForwarder 在 Netty 事件循环调用）。
     */
    public void onProxyResponse(byte[] data) {
        if (data == null || data.length == 0) {
            return;
        }
        // 下载流量由 ProxyHandler 统一记录，这里只做序号翻译与注入
        // 按 MSS 切分，避免注入超大 IP 包
        int offset = 0;
        while (offset < data.length) {
            int chunkLen = Math.min(MSS, data.length - offset);
            byte[] chunk = new byte[chunkLen];
            System.arraycopy(data, offset, chunk, 0, chunkLen);

            long seq;
            long ack;
            synchronized (lock) {
                if (closed) {
                    return;
                }
                seq = serverNextSeq;
                ack = clientNextSeq;
                serverNextSeq = (serverNextSeq + chunkLen) & 0xFFFFFFFFL;
            }
            injectToClient(seq, ack, PacketInjector.TCP_PSH | PacketInjector.TCP_ACK, chunk);
            offset += chunkLen;
        }
    }

    /**
     * 代理连接被远端关闭。
     */
    public void onProxyClosed() {
        close();
    }

    private void sendToProxyLocked(byte[] payload) {
        TrafficRecorder.recordTraffic(appName, payload.length, 0);
        ConnectionTracker.addSent(connection.getId(), payload.length);
        if (channelReady && channel != null && channel.isActive()) {
            writeToChannel(payload);
        } else {
            try {
                pending.write(payload);
            } catch (IOException e) {
                logger.error("缓存待发送数据失败", e);
            }
        }
    }

    private void flushPendingLocked() {
        if (pending.size() == 0) {
            return;
        }
        byte[] buffered = pending.toByteArray();
        pending.reset();
        writeToChannel(buffered);
    }

    private void writeToChannel(byte[] data) {
        ByteBuf buf = channel.alloc().buffer(data.length);
        buf.writeBytes(data);
        channel.writeAndFlush(buf).addListener(f -> {
            if (!f.isSuccess()) {
                logger.error("通过代理发送请求数据失败", f.cause());
            }
        });
    }

    private void close() {
        synchronized (lock) {
            if (closed) {
                return;
            }
            closed = true;
        }
        Channel ch = channel;
        if (ch != null) {
            ch.close();
        }
        TrafficRecorder.decrementConnections(appName);
        ConnectionTracker.close(connection.getId());
        if (closeCallback != null) {
            closeCallback.run();
        }
    }

    /** 代理规则的可读标签：优先描述，其次应用名与目标地址 */
    private static String ruleLabel(ProxyRule rule) {
        if (rule == null) {
            return "未匹配";
        }
        if (rule.getDescription() != null && !rule.getDescription().trim().isEmpty()) {
            return rule.getDescription().trim();
        }
        String app = rule.getAppName() == null ? "" : rule.getAppName().trim();
        String targets = rule.getTargetHosts() == null ? "" : rule.getTargetHosts().trim();
        if (!app.isEmpty() && !targets.isEmpty()) {
            return app + " -> " + targets;
        }
        if (!app.isEmpty()) {
            return app;
        }
        if (!targets.isEmpty()) {
            return targets;
        }
        return "规则#" + (rule.getId() == null ? "-" : rule.getId());
    }

    public boolean isClosed() {
        return closed;
    }

    public ProxyClient getProxyClient() {
        return proxyClient;
    }

    public String getTargetHost() {
        return targetHost;
    }

    public int getTargetPort() {
        return targetPort;
    }

    public String getAppName() {
        return appName;
    }
}
