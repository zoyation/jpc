package com.tony.jpc.core.interceptor;

/**
 * 网络拦截器接口 - 操作系统级别的网络请求拦截
 */
public interface NetworkInterceptor {

    /**
     * 启动拦截器
     */
    void start();
    
    /**
     * 停止拦截器
     */
    void stop();
    
    /**
     * 是否正在运行
     */
    boolean isRunning();
    
    /**
     * 获取拦截器类型
     */
    String getType();
    
    /**
     * 获取支持的操作系统
     */
    String getSupportedOS();
}
