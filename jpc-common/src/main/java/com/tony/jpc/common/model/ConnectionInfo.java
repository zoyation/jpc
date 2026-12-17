package com.tony.jpc.common.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * 单条实时连接信息。
 * <p>
 * 与 {@link TrafficStats}（按应用汇总）互补：这里记录每一条被代理的连接从建立到关闭的
 * 完整生命周期，包括目标地址、命中的代理规则、使用的代理服务器、收发流量与状态。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConnectionInfo {

    /** 日志时间格式：12.17 12:45:39 */
    private static final DateTimeFormatter LOG_TIME =
            DateTimeFormatter.ofPattern("MM.dd HH:mm:ss");

    /** 连接唯一 ID */
    private String id;

    /** 应用名称 */
    private String appName;

    /** 目标地址 host:port */
    private String targetAddress;

    /** 连接建立（被拦截）时间，毫秒时间戳 */
    private long startTime;

    /** 连接结束时间，毫秒时间戳；未结束为 null */
    private Long endTime;

    /** 状态：CONNECTING / ACTIVE / CLOSED / FAILED */
    private String status;

    /** 命中的代理规则描述 */
    private String proxyRule;

    /** 代理服务器地址 host:port */
    private String proxyServer;

    /** 代理协议：SOCKS5 / SOCKS4 / HTTP / HTTPS */
    private String protocol;

    /** 发送流量（字节） */
    @Builder.Default
    private long sentBytes = 0L;

    /** 接收流量（字节） */
    @Builder.Default
    private long receivedBytes = 0L;

    /** 失败原因 */
    private String failReason;

    public synchronized void addSent(long bytes) {
        this.sentBytes += bytes;
    }

    public synchronized void addReceived(long bytes) {
        this.receivedBytes += bytes;
    }

    /** 连接是否已终结（关闭或失败） */
    public boolean isFinished() {
        return "CLOSED".equals(status) || "FAILED".equals(status);
    }

    /** 格式化的连接时间 */
    public String getFormattedStartTime() {
        return formatTime(startTime);
    }

    /** 格式化的结束时间 */
    public String getFormattedEndTime() {
        return endTime == null ? "" : formatTime(endTime);
    }

    /** 连接持续时间（毫秒），未结束则到现在 */
    public long getDurationMillis() {
        long end = endTime == null ? System.currentTimeMillis() : endTime;
        return Math.max(0, end - startTime);
    }

    /** 格式化的持续时间 */
    public String getFormattedDuration() {
        long ms = getDurationMillis();
        if (ms < 1000) {
            return ms + " ms";
        }
        if (ms < 60_000) {
            return String.format("%.1f s", ms / 1000.0);
        }
        return String.format("%d min %d s", ms / 60_000, (ms % 60_000) / 1000);
    }

    public String getFormattedSent() {
        return formatBytes(sentBytes);
    }

    public String getFormattedReceived() {
        return formatBytes(receivedBytes);
    }

    public long getTotalBytes() {
        return sentBytes + receivedBytes;
    }

    public String getFormattedTotal() {
        return formatBytes(getTotalBytes());
    }

    private static String formatTime(long epochMillis) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), ZoneId.systemDefault())
                .format(LOG_TIME);
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024L * 1024) {
            return String.format("%.2f KB", bytes / 1024.0);
        }
        if (bytes < 1024L * 1024 * 1024) {
            return String.format("%.2f MB", bytes / (1024.0 * 1024.0));
        }
        return String.format("%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }
}
