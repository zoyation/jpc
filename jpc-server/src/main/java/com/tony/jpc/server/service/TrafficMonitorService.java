package com.tony.jpc.server.service;

import com.tony.jpc.common.model.ConnectionInfo;
import com.tony.jpc.common.model.TrafficStats;
import com.tony.jpc.core.handler.ConnectionTracker;
import com.tony.jpc.core.handler.TrafficRecorder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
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
     * 实时监控数据（保留兼容）
     */
    public TrafficStats getRealtimeStats() {
        return getTotalTrafficStats();
    }

    // ==================== 实时连接监控 ====================

    /** 实时连接统计：总连接、活跃、失败、已关闭 */
    public Map<String, Object> getConnectionStats() {
        return ConnectionTracker.getStats();
    }

    /** 当前活跃连接 */
    public List<ConnectionInfo> getActiveConnections() {
        return ConnectionTracker.getActiveConnections();
    }

    /** 最近结束的连接 */
    public List<ConnectionInfo> getRecentConnections() {
        return ConnectionTracker.getRecentConnections();
    }

    /** 连接日志 */
    public List<String> getConnectionLogs() {
        return ConnectionTracker.getLogs();
    }

    /** 清空所有连接信息与日志 */
    public void clearConnections() {
        ConnectionTracker.clear();
        logger.info("已清除所有连接信息与日志");
    }
}
