package com.tony.jpc.core.interceptor.transparent;

import com.sun.jna.Library;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.Native;
import com.sun.jna.Structure;
import io.netty.channel.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.List;

/**
 * Unix 平台 socket 相关的 JNA 工具：反射获取 Netty Channel 的文件描述符、
 * getsockopt(SO_ORIGINAL_DST) / getsockname 调用、sockaddr_in 解析。
 */
public final class JnaSockUtil {

    private static final Logger logger = LoggerFactory.getLogger(JnaSockUtil.class);

    /** Linux: SOL_IP */
    public static final int SOL_IP = 0;
    /** Linux: SO_ORIGINAL_DST（REDIRECT/NAT 后取原始目标） */
    public static final int SO_ORIGINAL_DST = 80;

    /** 延迟加载 libc：纯字节解析（toAddress）不应依赖 native 库 */
    private static class LibcHolder {
        static final LibC LIBC = Native.load("c", LibC.class);
    }

    private JnaSockUtil() {
    }

    public interface LibC extends Library {
        int getsockopt(int sockfd, int level, int optname, SockaddrIn optval, IntByReference optlen);

        int getsockname(int sockfd, SockaddrIn addr, IntByReference addrlen);
    }

    /** C struct sockaddr_in（IPv4） */
    public static class SockaddrIn extends Structure {
        public short sin_family;
        /** 网络字节序 */
        public short sin_port;
        /** 网络字节序 */
        public int sin_addr;
        public byte[] sin_zero = new byte[8];

        @Override
        protected List<String> getFieldOrder() {
            return Arrays.asList("sin_family", "sin_port", "sin_addr", "sin_zero");
        }
    }

    public static LibC libc() {
        return LibcHolder.LIBC;
    }

    /**
     * 反射获取 Netty NIO Channel 底层的文件描述符。
     * Java 8 为 int 字段；Java 9+ 为 FileDescriptor 对象。模块封装时可能需要 --add-opens。
     */
    public static int getFd(Channel channel) throws Exception {
        if (!channel.getClass().getName().contains("NioSocketChannel")) {
            throw new IllegalStateException("仅支持 NIO SocketChannel，实际：" + channel.getClass().getName());
        }
        Object javaChannel = invokeJavaChannel(channel);
        Object fdObj = findFieldValue(javaChannel.getClass(), javaChannel, "fd");
        if (fdObj instanceof Number) {
            return ((Number) fdObj).intValue();
        }
        Object num = findFieldValue(fdObj.getClass(), fdObj, "fd");
        if (num instanceof Number) {
            return ((Number) num).intValue();
        }
        throw new IllegalStateException("无法解析文件描述符");
    }

    /** 反射调用 Netty AbstractNioChannel.javaChannel()（protected） */
    private static Object invokeJavaChannel(Channel channel) throws Exception {
        Class<?> current = channel.getClass();
        while (current != null) {
            try {
                Method method = current.getDeclaredMethod("javaChannel");
                method.setAccessible(true);
                return method.invoke(channel);
            } catch (NoSuchMethodException e) {
                current = current.getSuperclass();
            }
        }
        throw new NoSuchMethodException("javaChannel on " + channel.getClass().getName());
    }

    private static Object findFieldValue(Class<?> type, Object target, String name) throws Exception {
        Class<?> current = type;
        while (current != null) {
            try {
                Field field = current.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException e) {
                current = current.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name + " on " + type.getName());
    }

    /** 把 sockaddr_in 转成 InetSocketAddress，处理网络字节序 */
    public static InetSocketAddress toAddress(SockaddrIn addr) {
        int port = ((addr.sin_port & 0xFF) << 8) | ((addr.sin_port >> 8) & 0xFF);
        int ip = Integer.reverseBytes(addr.sin_addr);
        try {
            byte[] bytes = {
                    (byte) ((ip >> 24) & 0xFF),
                    (byte) ((ip >> 16) & 0xFF),
                    (byte) ((ip >> 8) & 0xFF),
                    (byte) (ip & 0xFF)
            };
            return new InetSocketAddress(InetAddress.getByAddress(bytes), port);
        } catch (Exception e) {
            logger.warn("解析原始目标地址失败: ip={}, port={}", ip, port, e);
            return null;
        }
    }
}
