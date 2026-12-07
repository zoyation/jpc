package com.tony.jpc.core.handler;

import com.tony.jpc.common.constant.JpcConstants;
import com.tony.jpc.common.model.TrafficStats;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 流量统计记录器
 */
public class TrafficRecorder {

    private static final Logger logger = LoggerFactory.getLogger(TrafficRecorder.class);
    
    /** 应用流量统计 Map */
    private static final Map<String, TrafficStats> trafficStatsMap = new ConcurrentHashMap<>();
    
    /** 总上传字节数 */
    private static final AtomicLong totalUploadBytes = new AtomicLong(0);
    
    /** 总下载字节数 */
    private static final AtomicLong totalDownloadBytes = new AtomicLong(0);
    
    /** 总请求数 */
    private static final AtomicLong totalRequests = new AtomicLong(0);
    
    /** 无法识别应用名时的兜底值 */
    private static final String UNKNOWN_APP = JpcConstants.UNKNOWN_APP;

    /**
     * 规范化应用名，保证可作为 Map 的键
     */
    private static String normalizeAppName(String appName) {
        return (appName == null || appName.isEmpty()) ? UNKNOWN_APP : appName;
    }

    /**
     * 创建初始值全为 0 的统计对象。
     * TrafficStats 使用 Lombok @Builder，未显式设置的字段不会保留初始值而是 null，
     * 后续自增会抛 NPE，因此这里必须把所有数值字段补齐。
     */
    private static TrafficStats newStats(String appName) {
        return TrafficStats.builder()
            .appName(appName)
            .totalRequests(0L)
            .uploadBytes(0L)
            .downloadBytes(0L)
            .activeConnections(0)
            .startTime(System.currentTimeMillis())
            .build();
    }

    /**
     * 记录一次请求。
     * 按被代理的连接计数：一条连接被拦截并交给代理时调用一次，与后续传输了多少数据分段无关。
     * @param appName 应用名称
     */
    public static void recordRequest(String appName) {
        appName = normalizeAppName(appName);

        TrafficStats stats = trafficStatsMap.computeIfAbsent(appName, TrafficRecorder::newStats);
        synchronized (stats) {
            stats.incrementRequests();
        }
        totalRequests.incrementAndGet();
    }

    /**
     * 记录流量（只累计字节数，不增加请求数）
     * @param appName 应用名称
     * @param uploadBytes 上传字节数
     * @param downloadBytes 下载字节数
     */
    public static void recordTraffic(String appName, long uploadBytes, long downloadBytes) {
        appName = normalizeAppName(appName);

        // 获取或创建应用的流量统计
        TrafficStats stats = trafficStatsMap.computeIfAbsent(appName, TrafficRecorder::newStats);

        // 更新统计数据
        synchronized (stats) {
            stats.addUpload(uploadBytes);
            stats.addDownload(downloadBytes);
            stats.setLastRequestTime(System.currentTimeMillis());
        }
        
        // 更新总计（请求数只在 recordRequest 中累计）
        totalUploadBytes.addAndGet(uploadBytes);
        totalDownloadBytes.addAndGet(downloadBytes);

        logger.debug("流量记录 - 应用：{}, 上传：{} bytes, 下载：{} bytes", 
            appName, uploadBytes, downloadBytes);
    }
    
    /**
     * 增加活跃连接数
     */
    public static void incrementConnections(String appName) {
        appName = normalizeAppName(appName);

        TrafficStats stats = trafficStatsMap.computeIfAbsent(appName, TrafficRecorder::newStats);
        synchronized (stats) {
            Integer count = stats.getActiveConnections();
            stats.setActiveConnections(count != null ? count + 1 : 1);
        }
    }
    
    /**
     * 减少活跃连接数
     */
    public static void decrementConnections(String appName) {
        TrafficStats stats = trafficStatsMap.get(appName);
        if (stats != null) {
            synchronized (stats) {
                Integer count = stats.getActiveConnections();
                if (count != null && count > 0) {
                    stats.setActiveConnections(count - 1);
                }
            }
        }
    }
    
    /**
     * 获取所有应用的流量统计
     */
    public static Map<String, TrafficStats> getAllTrafficStats() {
        return new ConcurrentHashMap<>(trafficStatsMap);
    }
    
    /**
     * 获取指定应用的流量统计
     */
    public static TrafficStats getTrafficStats(String appName) {
        return trafficStatsMap.get(appName);
    }
    
    /**
     * 清除指定应用的流量统计。
     * 原地重置而不是移除对象：该应用可能还有存活的代理会话，移除后它们关闭时会把
     * 新建统计对象里的活跃连接数扣错。
     */
    public static void clearTrafficStats(String appName) {
        TrafficStats stats = trafficStatsMap.get(appName);
        if (stats != null) {
            synchronized (stats) {
                stats.setTotalRequests(0L);
                stats.setUploadBytes(0L);
                stats.setDownloadBytes(0L);
                stats.setLastRequestTime(null);
                stats.setStartTime(System.currentTimeMillis());
            }
        }
    }
    
    /**
     * 清除所有流量统计
     */
    public static void clearAll() {
        trafficStatsMap.clear();
        totalUploadBytes.set(0);
        totalDownloadBytes.set(0);
        totalRequests.set(0);
    }
    
    /**
     * 获取总上传字节数
     */
    public static long getTotalUploadBytes() {
        return totalUploadBytes.get();
    }
    
    /**
     * 获取总下载字节数
     */
    public static long getTotalDownloadBytes() {
        return totalDownloadBytes.get();
    }
    
    /**
     * 获取总请求数
     */
    public static long getTotalRequests() {
        return totalRequests.get();
    }
}
