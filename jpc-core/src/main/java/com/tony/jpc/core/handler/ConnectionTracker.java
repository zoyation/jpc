package com.tony.jpc.core.handler;

import com.tony.jpc.common.model.ConnectionInfo;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 实时连接追踪器。
 * <p>
 * 记录每条被代理连接的生命周期（连接中 -> 已建立 -> 关闭/失败）、逐连接收发流量，
 * 并生成连接日志。与 {@link TrafficRecorder} 的按应用汇总统计相互独立，互不干扰。
 * <p>
 * 所有容器有界，避免长时间运行导致内存无限增长。
 */
public final class ConnectionTracker {

    private static final DateTimeFormatter LOG_TIME = DateTimeFormatter.ofPattern("MM.dd HH:mm:ss");

    /** 历史连接、日志最多保留条数 */
    private static final int MAX_HISTORY = 500;
    private static final int MAX_LOGS = 500;

    private static final AtomicLong SEQ = new AtomicLong(0);
    private static final AtomicLong TOTAL = new AtomicLong(0);
    private static final AtomicLong FAILED = new AtomicLong(0);
    private static final AtomicLong CLOSED = new AtomicLong(0);

    /** 当前活跃（含连接中）连接，按 id 索引 */
    private static final Map<String, ConnectionInfo> ACTIVE = new ConcurrentHashMap<>();

    /** 最近结束的连接 */
    private static final Deque<ConnectionInfo> HISTORY = new ArrayDeque<>();

    /** 连接日志（最新在前） */
    private static final Deque<String> LOGS = new ArrayDeque<>();

    private ConnectionTracker() {
    }

    /**
     * 登记一条新连接。此时状态为 CONNECTING，代理握手成功后由 {@link #markActive(String)} 转为 ACTIVE。
     */
    public static ConnectionInfo open(String appName, String targetAddress,
                                      String proxyRule, String proxyServer, String protocol) {
        String id = "C" + SEQ.incrementAndGet();
        ConnectionInfo info = ConnectionInfo.builder()
                .id(id)
                .appName(appName == null || appName.isEmpty() ? "unknown" : appName)
                .targetAddress(targetAddress)
                .startTime(System.currentTimeMillis())
                .status("CONNECTING")
                .proxyRule(proxyRule == null || proxyRule.isEmpty() ? "未匹配" : proxyRule)
                .proxyServer(proxyServer == null || proxyServer.isEmpty() ? "-" : proxyServer)
                .protocol(protocol == null || protocol.isEmpty() ? "-" : protocol)
                .build();
        ACTIVE.put(id, info);
        TOTAL.incrementAndGet();
        return info;
    }

    /** 代理握手成功，连接可用 */
    public static void markActive(String id) {
        ConnectionInfo info = ACTIVE.get(id);
        if (info == null) {
            return;
        }
        synchronized (info) {
            if (info.isFinished() || "ACTIVE".equals(info.getStatus())) {
                return;
            }
            info.setStatus("ACTIVE");
            appendLog(info, "open through proxy " + info.getProxyServer() + " " + info.getProtocol());
        }
    }

    /** 代理连接失败 */
    public static void markFailed(String id, String reason) {
        ConnectionInfo info = ACTIVE.get(id);
        if (info == null) {
            return;
        }
        synchronized (info) {
            if (info.isFinished()) {
                return;
            }
            info.setStatus("FAILED");
            info.setEndTime(System.currentTimeMillis());
            info.setFailReason(trim(reason));
        }
        ACTIVE.remove(id, info);
        pushHistory(info);
        FAILED.incrementAndGet();
        String tail = "failed through proxy " + info.getProxyServer() + " " + info.getProtocol();
        if (info.getFailReason() != null) {
            tail += " (" + info.getFailReason() + ")";
        }
        appendLog(info, tail);
    }

    /** 连接正常关闭（幂等：已失败或已关闭的连接不会重复记录） */
    public static void close(String id) {
        ConnectionInfo info = ACTIVE.get(id);
        if (info == null) {
            return;
        }
        synchronized (info) {
            if (info.isFinished()) {
                return;
            }
            info.setStatus("CLOSED");
            info.setEndTime(System.currentTimeMillis());
        }
        ACTIVE.remove(id, info);
        pushHistory(info);
        CLOSED.incrementAndGet();
        appendLog(info, "closed (sent " + info.getFormattedSent()
                + ", received " + info.getFormattedReceived() + ")");
    }

    /** 记录发送流量 */
    public static void addSent(String id, long bytes) {
        ConnectionInfo info = ACTIVE.get(id);
        if (info != null) {
            info.addSent(bytes);
        }
    }

    /** 记录接收流量 */
    public static void addReceived(String id, long bytes) {
        ConnectionInfo info = ACTIVE.get(id);
        if (info != null) {
            info.addReceived(bytes);
        }
    }

    /** 当前活跃连接（最新在前） */
    public static List<ConnectionInfo> getActiveConnections() {
        List<ConnectionInfo> result = new ArrayList<>(ACTIVE.values());
        result.sort(Comparator.comparingLong(ConnectionInfo::getStartTime).reversed());
        return result;
    }

    /** 最近结束的连接（最新在前） */
    public static List<ConnectionInfo> getRecentConnections() {
        synchronized (HISTORY) {
            List<ConnectionInfo> result = new ArrayList<>(HISTORY);
            result.sort(Comparator.comparingLong(ConnectionInfo::getStartTime).reversed());
            return result;
        }
    }

    /** 连接日志（最新在前） */
    public static List<String> getLogs() {
        synchronized (LOGS) {
            return new ArrayList<>(LOGS);
        }
    }

    /** 实时连接统计 */
    public static Map<String, Object> getStats() {
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalConnections", TOTAL.get());
        stats.put("activeConnections", ACTIVE.size());
        stats.put("failedConnections", FAILED.get());
        stats.put("closedConnections", CLOSED.get());
        return stats;
    }

    /** 清空所有连接与日志 */
    public static void clear() {
        ACTIVE.clear();
        synchronized (HISTORY) {
            HISTORY.clear();
        }
        synchronized (LOGS) {
            LOGS.clear();
        }
        TOTAL.set(0);
        FAILED.set(0);
        CLOSED.set(0);
    }

    private static void pushHistory(ConnectionInfo info) {
        synchronized (HISTORY) {
            HISTORY.addLast(info);
            while (HISTORY.size() > MAX_HISTORY) {
                HISTORY.removeFirst();
            }
        }
    }

    /** 生成形如：[12.17 12:45:39] msedge.exe -> 192.168.1.34:8000 open through proxy 180.76.239.81:1080 SOCKS5 */
    private static void appendLog(ConnectionInfo info, String tail) {
        String time = LocalDateTime.ofInstant(Instant.ofEpochMilli(System.currentTimeMillis()),
                ZoneId.systemDefault()).format(LOG_TIME);
        String line = "[" + time + "] " + info.getAppName() + " -> " + info.getTargetAddress() + " " + tail;
        synchronized (LOGS) {
            LOGS.addFirst(line);
            while (LOGS.size() > MAX_LOGS) {
                LOGS.removeLast();
            }
        }
    }

    private static String trim(String s) {
        if (s == null) {
            return null;
        }
        String result = s.trim();
        // 失败原因可能很长或带换行，截断保证日志与 JSON 整洁
        if (result.length() > 160) {
            result = result.substring(0, 160) + "...";
        }
        return result.replace("\r", " ").replace("\n", " ");
    }
}
