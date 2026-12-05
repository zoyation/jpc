package com.tony.jpc.core.interceptor;

import com.tony.jpc.common.model.ProxyRule;

import java.util.List;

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

    /**
     * 热更新代理规则（运行期规则增删改后调用）
     * 实现需刷新内部规则匹配器并清空相关缓存
     */
    default void updateRules(List<ProxyRule> rules) {
    }
}
