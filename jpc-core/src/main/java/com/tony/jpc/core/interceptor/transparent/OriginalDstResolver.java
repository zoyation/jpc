package com.tony.jpc.core.interceptor.transparent;

import io.netty.channel.Channel;

import java.net.InetSocketAddress;

/**
 * 从被防火墙重定向到本地监听端口的连接中解析"原始目标地址"。
 */
public interface OriginalDstResolver {

    /**
     * @return 原始目标地址；解析失败返回 null
     */
    InetSocketAddress resolve(Channel channel);
}
