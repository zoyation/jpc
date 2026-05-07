package com.tony.jpc.core.handler;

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
    
    /**
     * 记录流量
     * @param appName 应用名称
     * @param uploadBytes 上传字节数
     * @param downloadBytes 下载字节数
     */
    public static void recordTraffic(String appName, long uploadBytes, long downloadBytes) {
        if (appName == null || appName.isEmpty()) {
            appName = "unknown";
        }
        
        // 获取或创建应用的流量统计
        TrafficStats stats = trafficStatsMap.computeIfAbsent(appName, k -> {
            TrafficStats s = TrafficStats.builder()
                .appName(k)
                .totalRequests(0L)
                .uploadBytes(0L)
                .downloadBytes(0L)
                .activeConnections(0)
                .startTime(System.currentTimeMillis())
                .build();
            return s;
        });
        
        // 更新统计数据
        synchronized (stats) {
            stats.incrementRequests();
            stats.addUpload(uploadBytes);
            stats.addDownload(downloadBytes);
        }
        
        // 更新总计
        totalUploadBytes.addAndGet(uploadBytes);
        totalDownloadBytes.addAndGet(downloadBytes);
        totalRequests.incrementAndGet();
        
        logger.debug("流量记录 - 应用：{}, 上传：{} bytes, 下载：{} bytes", 
            appName, uploadBytes, downloadBytes);
    }
    
    /**
     * 增加活跃连接数
     */
    public static void incrementConnections(String appName) {
        TrafficStats stats = trafficStatsMap.computeIfAbsent(appName, k -> {
            return TrafficStats.builder()
                .appName(k)
                .startTime(System.currentTimeMillis())
                .build();
        });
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
     * 清除指定应用的流量统计
     */
    public static void clearTrafficStats(String appName) {
        trafficStatsMap.remove(appName);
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
