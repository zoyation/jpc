package com.tony.jpc.core.proxy;

import com.tony.jpc.core.handler.ProxyHandler;
import com.tony.jpc.core.handler.TrafficRecorder;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.ThreadLocalRandom;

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

    private final Object lock = new Object();
    private volatile Channel channel;
    private volatile boolean channelReady = false;
    private volatile boolean closed = false;

    // 序号跟踪（无符号 32 位，存 long）
    private long clientNextSeq;
    private long serverNextSeq;

    // 代理连接未就绪时缓存客户端数据，保证顺序
    private final ByteArrayOutputStream pending = new ByteArrayOutputStream();

    public TcpProxySession(ProxyClient proxyClient, PacketInjector injector,
                           InetSocketAddress clientAddr, InetSocketAddress targetAddr,
                           String targetHost, int targetPort, String appName,
                           Runnable closeCallback, long clientIsNextSeq) {
        this.proxyClient = proxyClient;
        this.injector = injector;
        this.clientAddr = clientAddr;
        this.targetAddr = targetAddr;
        this.targetHost = targetHost;
        this.targetPort = targetPort;
        this.appName = appName;
        this.closeCallback = closeCallback;
        this.clientNextSeq = clientIsNextSeq & 0xFFFFFFFFL;
        this.serverNextSeq = ThreadLocalRandom.current().nextInt() & 0xFFFFFFFFL;

        // 连接一旦被拦截并交给代理就计为一次请求，不必等到有 payload 经过；
        // 活跃连接数在 close() 中递减（close 保证只执行一次）
        TrafficRecorder.recordRequest(appName);
        TrafficRecorder.incrementConnections(appName);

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

        // 记录下载流量的处理器，先于响应注入处理器
        ch.pipeline().addLast(new ProxyHandler(targetHost, targetPort, appName));
        ch.pipeline().addLast(new ProxyDataForwarder(this));

        synchronized (lock) {
            channelReady = true;
            flushPendingLocked();
        }
    }

    private void onConnectFailed(Throwable ex) {
        logger.error("TCP 代理连接失败: {} -> {}:{}", clientAddr, targetHost, targetPort, ex);
        // 向客户端注入 RST，告知连接不可用
        injector.injectTcp(targetAddr, clientAddr, serverNextSeq, clientNextSeq,
                PacketInjector.TCP_RST | PacketInjector.TCP_ACK, new byte[0]);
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
        injector.injectTcp(targetAddr, clientAddr, seq, clientNextSeq,
                PacketInjector.TCP_SYN | PacketInjector.TCP_ACK, new byte[0]);
    }

    /**
     * 收到客户端数据（seq、ack、payload）。做去重后通过代理发送。
     */
    public void onClientData(long seq, long ack, byte[] payload) {
        if (closed || payload == null || payload.length == 0) {
            return;
        }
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
        // 客户端对合成 SYN-ACK / 注入数据的确认，无需处理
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
        injector.injectTcp(targetAddr, clientAddr, seq, ack,
                PacketInjector.TCP_FIN | PacketInjector.TCP_ACK, new byte[0]);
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
            injector.injectTcp(targetAddr, clientAddr, seq, ack,
                    PacketInjector.TCP_PSH | PacketInjector.TCP_ACK, chunk);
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
        if (closeCallback != null) {
            closeCallback.run();
        }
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
