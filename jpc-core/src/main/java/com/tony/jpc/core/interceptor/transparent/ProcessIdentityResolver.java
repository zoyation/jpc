package com.tony.jpc.core.interceptor.transparent;

import java.net.InetSocketAddress;

/**
 * 根据本地连接的源地址/端口尽力识别发起进程。
 */
public interface ProcessIdentityResolver {

    /**
     * @param localAddr 连接的本地端点（客户端源 IP:端口）
     * @param originalDst 原始目标
     * @return 进程信息，识别失败返回 {@link ProcessIdentity#UNKNOWN}
     */
    ProcessIdentity resolve(InetSocketAddress localAddr, InetSocketAddress originalDst);
}
