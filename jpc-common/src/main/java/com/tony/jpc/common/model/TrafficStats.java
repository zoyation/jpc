package com.tony.jpc.common.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 流量统计数据
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TrafficStats {

    /** 应用名称 */
    private String appName;
    
    /** 请求总数 */
    @Builder.Default
    private Long totalRequests = 0L;
    
    /** 上传字节数 */
    @Builder.Default
    private Long uploadBytes = 0L;
    
    /** 下载字节数 */
    @Builder.Default
    private Long downloadBytes = 0L;
    
    /** 当前活跃连接数 */
    @Builder.Default
    private Integer activeConnections = 0;
    
    /** 最后一次请求时间 */
    private Long lastRequestTime;
    
    /** 统计开始时间 */
    private Long startTime;
    
    /**
     * 增加请求计数
     */
    public void incrementRequests() {
        this.totalRequests++;
        this.lastRequestTime = System.currentTimeMillis();
    }
    
    /**
     * 增加上传流量
     */
    public void addUpload(long bytes) {
        this.uploadBytes += bytes;
    }
    
    /**
     * 增加下载流量
     */
    public void addDownload(long bytes) {
        this.downloadBytes += bytes;
    }
    
    /**
     * 获取总流量（字节）
     */
    public long getTotalTraffic() {
        return uploadBytes + downloadBytes;
    }
    
    /**
     * 格式化上传流量显示
     */
    public String getFormattedUpload() {
        return formatBytes(uploadBytes);
    }
    
    /**
     * 格式化下载流量显示
     */
    public String getFormattedDownload() {
        return formatBytes(downloadBytes);
    }
    
    /**
     * 格式化总流量显示
     */
    public String getFormattedTotal() {
        return formatBytes(getTotalTraffic());
    }
    
    /**
     * 格式化字节数显示
     */
    private String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        } else if (bytes < 1024 * 1024) {
            return String.format("%.2f KB", bytes / 1024.0);
        } else if (bytes < 1024 * 1024 * 1024) {
            return String.format("%.2f MB", bytes / (1024.0 * 1024.0));
        } else {
            return String.format("%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
        }
    }
}
