package com.tony.jpc.core.interceptor.transparent;

import com.sun.jna.ptr.IntByReference;
import io.netty.channel.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetSocketAddress;

/**
 * macOS 原始目标解析器：PF divert-to 把连接重定向到本地端口后，
 * 内核在该 socket 上保留原始目标，getsockname() 返回的就是原目标地址。
 */
public class MacOriginalDstResolver implements OriginalDstResolver {

    private static final Logger logger = LoggerFactory.getLogger(MacOriginalDstResolver.class);

    @Override
    public InetSocketAddress resolve(Channel channel) {
        try {
            int fd = JnaSockUtil.getFd(channel);
            JnaSockUtil.SockaddrIn addr = new JnaSockUtil.SockaddrIn();
            IntByReference len = new IntByReference(addr.size());
            int rc = JnaSockUtil.libc().getsockname(fd, addr, len);
            if (rc != 0) {
                logger.warn("getsockname 失败, rc={}, fd={}", rc, fd);
                return null;
            }
            return JnaSockUtil.toAddress(addr);
        } catch (Exception e) {
            logger.warn("解析 macOS 原始目标失败（可能需要 --add-opens java.base/sun.nio.ch）", e);
            return null;
        }
    }
}
