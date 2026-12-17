package com.tony.jpc.core.interceptor.transparent;

import com.sun.jna.ptr.IntByReference;
import io.netty.channel.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetSocketAddress;

/**
 * Linux 原始目标解析器：iptables REDIRECT 后用 getsockopt(SO_ORIGINAL_DST) 取原目标。
 */
public class LinuxOriginalDstResolver implements OriginalDstResolver {

    private static final Logger logger = LoggerFactory.getLogger(LinuxOriginalDstResolver.class);

    @Override
    public InetSocketAddress resolve(Channel channel) {
        try {
            int fd = JnaSockUtil.getFd(channel);
            JnaSockUtil.SockaddrIn addr = new JnaSockUtil.SockaddrIn();
            IntByReference len = new IntByReference(addr.size());
            int rc = JnaSockUtil.libc().getsockopt(fd, JnaSockUtil.SOL_IP,
                    JnaSockUtil.SO_ORIGINAL_DST, addr, len);
            if (rc != 0) {
                logger.warn("getsockopt(SO_ORIGINAL_DST) 失败, rc={}, fd={}", rc, fd);
                return null;
            }
            return JnaSockUtil.toAddress(addr);
        } catch (Exception e) {
            logger.warn("解析 Linux 原始目标失败（可能需要 --add-opens java.base/sun.nio.ch）", e);
            return null;
        }
    }
}
