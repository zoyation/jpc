package com.tony.jpc.server.service;

import com.tony.jpc.common.model.TrafficStats;
import com.tony.jpc.core.handler.TrafficRecorder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

/**
 * 流量监控服务
 */
public class TrafficMonitorService {

    private static final Logger logger = LoggerFactory.getLogger(TrafficMonitorService.class);
    
    /**
     * 获取所有应用的流量统计
     */
    public Map<String, TrafficStats> getAllTrafficStats() {
        return TrafficRecorder.getAllTrafficStats();
    }
    
    /**
     * 获取指定应用的流量统计
     */
    public TrafficStats getAppTrafficStats(String appName) {
        return TrafficRecorder.getTrafficStats(appName);
    }
    
    /**
     * 获取总流量统计
     */
    public TrafficStats getTotalTrafficStats() {
        long totalUpload = TrafficRecorder.getTotalUploadBytes();
        long totalDownload = TrafficRecorder.getTotalDownloadBytes();
        long totalRequests = TrafficRecorder.getTotalRequests();
        
        return TrafficStats.builder()
            .appName("total")
            .uploadBytes(totalUpload)
            .downloadBytes(totalDownload)
            .totalRequests(totalRequests)
            .build();
    }
    
    /**
     * 清除指定应用的流量统计
     */
    public void clearAppTrafficStats(String appName) {
        TrafficRecorder.clearTrafficStats(appName);
        logger.info("已清除应用 {} 的流量统计", appName);
    }
    
    /**
     * 清除所有流量统计
     */
    public void clearAllTrafficStats() {
        TrafficRecorder.clearAll();
        logger.info("已清除所有流量统计");
    }
    
    /**
     * 实时监控数据（用于 WebSocket 推送）
     */
    public TrafficStats getRealtimeStats() {
        return getTotalTrafficStats();
    }
}
