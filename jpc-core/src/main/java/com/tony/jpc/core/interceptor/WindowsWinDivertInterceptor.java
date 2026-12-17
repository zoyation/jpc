package com.tony.jpc.core.interceptor;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.Psapi;
import com.sun.jna.platform.win32.WinNT;
import com.tony.jpc.common.constant.JpcConstants;
import com.tony.jpc.common.model.ProxyRule;
import com.tony.jpc.common.model.ProxyServerConfig;
import com.tony.jpc.core.interceptor.windivert.WinDivertLibrary;
import com.tony.jpc.core.proxy.PacketInjector;
import com.tony.jpc.core.proxy.ProxyClient;
import com.tony.jpc.core.proxy.Socks5UdpRelayManager;
import com.tony.jpc.core.proxy.TcpProxySession;
import com.tony.jpc.core.util.ProcessInfoUtil;
import com.tony.jpc.core.util.WinDivertLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Windows WinDivert 网络拦截器
 * <p>
 * 使用 WinDivert 库在用户态拦截和重定向网络数据包
 * 需要管理员权限运行
 */
public class WindowsWinDivertInterceptor implements NetworkInterceptor {

    private static final Logger logger = LoggerFactory.getLogger(WindowsWinDivertInterceptor.class);

    /**
     * 代理规则列表（规则热更新时可替换）
     */
    private volatile List<ProxyRule> rules;

    /**
     * 代理服务器配置列表
     */
    private final List<ProxyServerConfig> proxyServers;

    /**
     * 是否正在运行
     */
    private volatile boolean running = false;

    /**
     * WinDivert 句柄
     */
    private Pointer winDivertHandle = null;

    /**
     * 规则匹配器
     */
    private RuleMatcher ruleMatcher;

    /**
     * 代理客户端缓存
     */
    private Map<String, ProxyClient> proxyClientCache = new ConcurrentHashMap<>();

    /**
     * SOCKS5 UDP 中继管理器缓存 (key: proxyServerId, value: Socks5UdpRelayManager)
     */
    private Map<String, Socks5UdpRelayManager> udpRelayManagerCache = new ConcurrentHashMap<>();

    /**
     * TCP 代理会话缓存 (key: 64位 (srcPort,dstIp,dstPort), value: TcpProxySession)
     */
    private Map<Long, TcpProxySession> tcpSessions = new ConcurrentHashMap<>();

    /**
     * 数据包注入器（把响应数据注入回网络栈）
     */
    private PacketInjector packetInjector;

    /**
     * 端口到进程ID的映射缓存 (key: localPort_remoteAddr_remotePort, value: processId)
     */
    private Map<String, Integer> portProcessMap = new ConcurrentHashMap<>();

    /**
     * 规则匹配结果缓存 (key: appName_appPath_url, value: matchedRule)
     */
    private Map<String, ProxyRule> ruleMatchCache = new ConcurrentHashMap<>();

    /**
     * 规则匹配缓存最大大小
     */
    private static final int RULE_MATCH_CACHE_MAX_SIZE = 1000;

    /** WinDivert 过滤规则：捕获所有出站流量，排除发往本地回环地址的请求 */
    private static final String WIN_DIVERT_FILTER =
            "outbound and not ip.DstAddr == " + JpcConstants.LOOPBACK_ADDRESS;

    /** IP 协议号：TCP */
    private static final int PROTOCOL_TCP = 6;

    /** IP 协议号：UDP */
    private static final int PROTOCOL_UDP = 17;

    /**
     * 系统服务端口，直接放行不代理：DNS, DHCP, NTP, NetBIOS, SSDP, mDNS, LLMNR
     */
    private static final int[] BYPASS_DST_PORTS = {53, 67, 68, 123, 137, 138, 139, 445, 1900, 5353, 5355};

    /**
     * 是否是需要直接放行的系统服务端口
     */
    private static boolean isBypassPort(int port) {
        for (int bypassPort : BYPASS_DST_PORTS) {
            if (bypassPort == port) {
                return true;
            }
        }
        return false;
    }

    /** Win32 错误码：ERROR_IO_PENDING（异步 I/O 进行中） */
    private static final int ERROR_IO_PENDING = 997;

    /** Win32 错误码：ERROR_OPERATION_ABORTED（操作已中止，句柄被关闭） */
    private static final int ERROR_OPERATION_ABORTED = 116;

    /** Win32 错误码：ERROR_INSUFFICIENT_BUFFER（缓冲区不足） */
    private static final int ERROR_INSUFFICIENT_BUFFER = 122;

    /**
     * 上次更新端口映射的时间
     */
    private long lastPortMapUpdateTime = 0;

    /**
     * 端口映射更新默认间隔（毫秒）
     */
    private static final long DEFAULT_PORT_MAP_UPDATE_INTERVAL = 500;

    /**
     * 端口映射更新间隔（毫秒），可通过 setPortMapUpdateInterval 调整。
     * 过小会增加 GetExtendedTcpTable 调用频率，过大会降低新连接 PID 命中率。
     */
    private volatile long portMapUpdateInterval = DEFAULT_PORT_MAP_UPDATE_INTERVAL;

    /**
     * 端口映射未命中时立即刷新的节流间隔（毫秒）
     */
    private static final long PORT_MAP_REFRESH_THROTTLE_MS = 100;

    /**
     * 进程信息缓存 (key: processId, value: 进程名和路径)
     */
    private final Map<Integer, ProcessInfo> processInfoCache = new ConcurrentHashMap<>();

    /**
     * 进程信息缓存最大大小
     */
    private static final int PROCESS_INFO_CACHE_MAX_SIZE = 5000;

    /**
     * 直连连接缓存 (key: 64位 (srcPort,dstIp,dstPort), value: true 表示该连接无需代理)
     */
    private final Map<Long, Boolean> directConnectionCache = new ConcurrentHashMap<>();

    /**
     * 直连连接缓存最大大小
     */
    private static final int DIRECT_CONNECTION_CACHE_MAX_SIZE = 10000;

    /**
     * 已输出"规则命中"日志的连接去重集合。
     * TCP 靠会话短路天然只命中一次，但 UDP 无连接、每个包都会走规则匹配，
     * 这里保证同一连接只输出一条 INFO 日志，避免按包刷屏。
     */
    private final Map<Long, Boolean> ruleHitLogged = new ConcurrentHashMap<>();

    /** 规则命中日志去重集合最大大小 */
    private static final int RULE_HIT_LOGGED_MAX_SIZE = 10000;

    /**
     * 拦截线程
     */
    private Thread interceptThread;
    WinDivertLibrary instance;

    /** 接收长度输出参数（复用，避免每包分配） */
    private final int[] recvLenHolder = new int[1];

    /** 发送长度输出参数（复用，避免每包分配） */
    private final int[] sendLenHolder = new int[1];

    public WindowsWinDivertInterceptor(List<ProxyRule> rules, List<ProxyServerConfig> proxyServers) {
        this.rules = rules;
        this.proxyServers = proxyServers;
        this.ruleMatcher = new RuleMatcher();
        this.ruleMatcher.updateRules(rules);
    }

    @Override
    public void start() {
        if (running) {
            logger.warn("WinDivert 拦截器已经在运行");
            return;
        }

        try {
            // 加载 WinDivert DLL
            loadWinDivert();

            // 打开 WinDivert 句柄
            openWinDivert();

            // 启动拦截线程
            startInterceptThread();

            running = true;
            logger.info("Windows WinDivert 拦截器已启动");

        } catch (Exception e) {
            logger.error("启动 WinDivert 拦截器失败", e);
            throw new RuntimeException("启动 WinDivert 拦截器失败", e);
        }
    }

    @Override
    public void stop() {
        if (!running) {
            return;
        }

        try {
            // 停止拦截线程
            stopInterceptThread();

            // 关闭 WinDivert 句柄
            closeWinDivert();

            // 关闭所有代理客户端
            closeAllProxyClients();

            // 清理缓存
            clearCaches();

            // 清理临时文件
            WinDivertLoader.cleanup();

            running = false;
            logger.info("Windows WinDivert 拦截器已停止");

        } catch (Exception e) {
            logger.error("停止 WinDivert 拦截器失败", e);
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public String getType() {
        return "Windows WinDivert";
    }

    @Override
    public String getSupportedOS() {
        return "windows";
    }

    /**
     * 清空规则匹配缓存
     * <p>
     * 当代理规则更新时调用，确保新的规则立即生效
     */
    public void clearRuleMatchCache() {
        ruleMatchCache.clear();
        directConnectionCache.clear();  // 规则变更，直连决策缓存一并失效
        ruleHitLogged.clear();          // 规则变更后允许重新输出命中日志
        logger.info("规则匹配缓存已清空");
    }

    @Override
    public void updateRules(List<ProxyRule> rules) {
        this.rules = rules;
        // 刷新规则匹配器（此前只持有启动时的规则快照，运行期新增的规则一直不生效）
        ruleMatcher.updateRules(rules);
        // 清空规则匹配缓存与直连决策缓存，让新规则立即生效
        clearRuleMatchCache();
        logger.info("拦截器规则已热更新，共 {} 条规则", rules == null ? 0 : rules.size());
    }

    /**
     * 设置端口映射刷新间隔（毫秒）。
     */
    public void setPortMapUpdateInterval(long intervalMs) {
        if (intervalMs > 0) {
            this.portMapUpdateInterval = intervalMs;
            logger.info("端口映射刷新间隔已设置为 {} ms", intervalMs);
        }
    }

    /**
     * 加载 WinDivert DLL
     */
    private void loadWinDivert() {
        logger.debug("加载 WinDivert DLL...");

        // 使用 WinDivertLoader 从 JAR 包中提取并加载
        WinDivertLoader.load();

        logger.info("WinDivert DLL 加载成功");
    }

    /**
     * 打开 WinDivert 句柄
     */
    private void openWinDivert() throws IOException {
        logger.debug("打开 WinDivert 句柄...");
        // 验证 WinDivert 库是否已正确加载
        try {
            instance = WinDivertLibrary.createInstance();
            logger.debug("WinDivert 库已成功加载");
        } catch (UnsatisfiedLinkError e) {
            logger.error("WinDivert 库未正确加载: {}", e.getMessage());
            throw new IOException("WinDivert 库未正确加载。请确保：\n" +
                    "1. 以管理员权限运行程序\n" +
                    "2. WinDivert.dll 和 WinDivert.sys 文件存在且版本匹配\n" +
                    "3. 系统架构匹配（64位程序需要64位 WinDivert）", e);
        }

        // 构建过滤规则：过滤所有输出本地请求，不包括发往本地的请求
        // WinDivert 过滤规则语法参考：https://github.com/basil00/Divert/wiki/WinDivert-Filter-Language
        String filter = WIN_DIVERT_FILTER;
        // 其他常用过滤规则示例：
        // "outbound" - 只捕获出站流量
        // "inbound" - 只捕获入站流量
        // "tcp" - 只捕获 TCP 流量
        // "udp" - 只捕获 UDP 流量
        // "outbound and tcp.DstPort == 80" - 只捕获出站 HTTP 流量

        logger.info("WinDivert 过滤规则: {}", filter);
        logger.info("WinDivert DLL: {}, 驱动: {}",
                WinDivertLoader.getDllFile(), WinDivertLoader.getSysFile());

        // 调用 WinDivertOpen
        // layer: WINDIVERT_LAYER_NETWORK = 0 (网络层)
        // priority: 0 = 默认优先级
        // flags: 0 = 默认标志
        logger.debug("调用 WinDivertOpen(filter=\"{}\", layer={}, priority=0, flags=0)",
                filter, WinDivertLibrary.WINDIVERT_LAYER_NETWORK);
        winDivertHandle = instance.WinDivertOpen(
                filter,
                WinDivertLibrary.WINDIVERT_LAYER_NETWORK,
                (short) 0,
                0L
        );

        // 检查句柄是否为 INVALID_HANDLE_VALUE (-1)
        // 注意：WinDivertOpen 失败时返回 INVALID_HANDLE_VALUE，而不是 NULL
        if (winDivertHandle == null) {
            int errorCode = getLastError();
            String errorMsg = getWinDivertErrorMessage(errorCode);
            logger.error("WinDivertOpen 返回 NULL - 错误代码: {}, 错误信息: {}", errorCode, errorMsg);
            throw new IOException("WinDivertOpen 失败: " + errorMsg + " (错误代码: " + errorCode + ")");
        }

        long handleValue = Pointer.nativeValue(winDivertHandle);
        logger.debug("WinDivertOpen 返回句柄值: {}", handleValue);

        if (handleValue == -1L) {
            int errorCode = getLastError();
            String errorMsg = getWinDivertErrorMessage(errorCode);
            logger.error("WinDivertOpen 返回无效句柄 (INVALID_HANDLE_VALUE) - 错误代码: {}, 错误信息: {}", errorCode, errorMsg);
            logger.error("可能的原因：");
            logger.error("1. 没有以管理员权限运行");
            logger.error("2. WinDivert 服务残留，ImagePath 指向已删除的驱动文件（错误 3）");
            logger.error("3. WinDivert.sys 被安全软件拦截或驱动签名验证失败");
            logger.error("4. 过滤规则语法错误");
            logger.error("5. 已加载其他版本的 WinDivert 驱动，版本不匹配");
            if (errorCode == 3) {
                logger.error("可用管理员命令检查残留服务: sc query WinDivert & sc qc WinDivert");
            }
            winDivertHandle = null;
            throw new IOException("WinDivertOpen 失败: " + errorMsg + " (错误代码: " + errorCode + ")");
        }

        logger.info("WinDivert 句柄打开成功: {} (native value: {})", winDivertHandle, handleValue);

        // 初始化数据包注入器
        packetInjector = new PacketInjector(instance, winDivertHandle);

        // 可选：配置 WinDivert 参数
        configureWinDivertParams();
    }

    /**
     * 配置 WinDivert 参数
     * 示例：设置队列长度、获取驱动版本等
     */
    private void configureWinDivertParams() {
        try {
            // 示例1：获取驱动版本
            long[] majorVersion = new long[1];
            if (instance.WinDivertGetParam(winDivertHandle, WinDivertLibrary.WINDIVERT_PARAM_VERSION_MAJOR, majorVersion)) {
                long[] minorVersion = new long[1];
                instance.WinDivertGetParam(winDivertHandle, WinDivertLibrary.WINDIVERT_PARAM_VERSION_MINOR, minorVersion);
                logger.info("WinDivert 驱动版本: {}.{}", majorVersion[0], minorVersion[0]);
            }

            // 示例2：设置队列长度（默认值为 4096）
            // 增加队列长度以减少高负载下的丢包风险
            // 对于高流量场景，建议设置为 32768 或更高
            boolean setResult = instance.WinDivertSetParam(
                    winDivertHandle,
                    WinDivertLibrary.WINDIVERT_PARAM_QUEUE_LENGTH,
                    32768L  // 设置队列为 32768 个数据包（是默认值的 8 倍）
            );
            if (setResult) {
                logger.info("WinDivert 队列长度已设置为 32768");
            } else {
                int errorCode = getLastError();
                logger.warn("设置 WinDivert 队列长度失败 - 错误代码: {}", errorCode);
            }

            // 示例3：获取当前队列长度
            long[] queueLength = new long[1];
            if (instance.WinDivertGetParam(winDivertHandle, WinDivertLibrary.WINDIVERT_PARAM_QUEUE_LENGTH, queueLength)) {
                logger.info("当前 WinDivert 队列长度: {}", queueLength[0]);
            }

            // 示例4：设置队列时间（毫秒）
            // 控制数据包在队列中的最大等待时间，降低延迟
            boolean setTimeResult = instance.WinDivertSetParam(
                    winDivertHandle,
                    WinDivertLibrary.WINDIVERT_PARAM_QUEUE_TIME,
                    1000L  // 1 秒超时，降低延迟
            );
            if (setTimeResult) {
                logger.info("WinDivert 队列超时时间已设置为 1000ms");
            }

            // 示例5：设置队列大小限制（批量处理）
            boolean setSizeResult = instance.WinDivertSetParam(
                    winDivertHandle,
                    WinDivertLibrary.WINDIVERT_PARAM_QUEUE_SIZE,
                    4096L  // 每次最多处理 4096 个数据包
            );
            if (setSizeResult) {
                logger.info("WinDivert 队列批量处理大小已设置为 4096");
            }

        } catch (Exception e) {
            logger.warn("配置 WinDivert 参数时出错（非致命错误）", e);
        }
    }

    /**
     * 启动拦截线程
     */
    private void startInterceptThread() {
        interceptThread = new Thread(() -> {
            logger.info("WinDivert 拦截线程启动");

            int packetCount = 0;
            int droppedCount = 0;  // 统计丢包数
            long lastLogTime = System.currentTimeMillis();

            ByteBuffer packetBuffer = ByteBuffer.allocateDirect(65536);
            WinDivertLibrary.WINDIVERT_ADDRESS address = new WinDivertLibrary.WINDIVERT_ADDRESS();

            while (running && !Thread.currentThread().isInterrupted()) {
                try {
                    // 接收数据包（阻塞调用，直到有数据包或超时）
                    int readBytes = recvPacket(packetBuffer, address);

                    if (readBytes > 0) {
                        packetCount++;

                        // 每 10 秒记录一次统计信息
                        long now = System.currentTimeMillis();
                        if (now - lastLogTime > 10000) {
                            logger.debug("已拦截 {} 个数据包，丢包 {} 个", packetCount, droppedCount);
                            lastLogTime = now;
                        }

                        // 快速路径：对于不需要代理的数据包直接转发，减少处理延迟
                        if (shouldBypassProcessing(packetBuffer, address, readBytes)) {
                            sendPacket(packetBuffer, address, readBytes);
                        } else {
                            // 处理数据包（同步处理，确保不丢包）
                            handlePacket(packetBuffer, address, readBytes);
                        }

                    } else if (readBytes == -1) {
                        // recvPacket 返回 -1 可能是错误或无数据
                        // 短暂休眠，避免 CPU 空转
                        Thread.sleep(1);
                    }

                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception e) {
                    if (running) {
                        logger.error("拦截数据包异常，可能导致丢包", e);
                        droppedCount++;
                    }
                }
            }

            logger.info("WinDivert 拦截线程退出，共处理 {} 个数据包，丢包 {} 个", packetCount, droppedCount);
        }, "WinDivert-Interceptor");

        interceptThread.setDaemon(false);  // 改为非守护线程，确保完整关闭
        interceptThread.setPriority(Thread.MAX_PRIORITY);  // 提高线程优先级，减少漏包
        interceptThread.start();
    }

    /**
     * 停止拦截线程
     */
    private void stopInterceptThread() {
        if (interceptThread != null) {
            interceptThread.interrupt();
            try {
                interceptThread.join(5000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * 接收数据包
     */
    private int recvPacket(ByteBuffer buffer, WinDivertLibrary.WINDIVERT_ADDRESS address) {
        // 检查句柄是否有效
        if (winDivertHandle == null) {
            logger.error("WinDivert 句柄为空，无法接收数据包");
            return -1;
        }

        // 重置缓冲区：position=0, limit=capacity
        buffer.clear();

        // 注意：参数顺序必须与 C 语言原型一致
        // WinDivertRecv(handle, pPacket, packetLen, pRecvLen, pAddr)
        boolean success = instance.WinDivertRecv(
                winDivertHandle,
                buffer,
                buffer.capacity(),  // 缓冲区最大容量
                recvLenHolder,      // 输出：实际接收的字节数
                address             // 输出：数据包地址信息
        );

        if (!success) {
            int errorCode = getLastError();

            // ERROR_IO_PENDING (997) 表示异步操作未完成，继续等待
            // 这不是错误，但 WinDivertRecv 是阻塞调用，不应该返回这个错误
            if (errorCode == ERROR_IO_PENDING) {
                logger.debug("WinDivertRecv 返回 ERROR_IO_PENDING，继续等待");
                return -1;
            }

            // ERROR_NO_DATA (116) 表示没有更多数据，正常情况
            if (errorCode == ERROR_OPERATION_ABORTED) {
                return -1;
            }

            // ERROR_INVALID_HANDLE (6) 表示句柄无效
            if (errorCode == 6) {
                logger.error("WinDivert 句柄无效！句柄值: {}",
                        winDivertHandle != null ? Pointer.nativeValue(winDivertHandle) : "null");
            } else {
                logger.error("WinDivertRecv 失败 - 错误代码: {}, 错误信息: {}",
                        errorCode, getWinDivertErrorMessage(errorCode));
            }
            return -1;
        }

        // 验证接收长度
        if (recvLenHolder[0] <= 0) {
            logger.warn("WinDivertRecv 返回无效长度: {}", recvLenHolder[0]);
            return -1;
        }

        // 设置 ByteBuffer 的 limit 为实际接收的数据长度
        buffer.limit(recvLenHolder[0]);

        logger.debug("WinDivertRecv 成功 - 接收长度: {}", recvLenHolder[0]);
        return recvLenHolder[0];
    }

    /**
     * 判断是否可以绕过完整处理直接转发（快速路径优化）
     */
    private boolean shouldBypassProcessing(ByteBuffer packet, WinDivertLibrary.WINDIVERT_ADDRESS address, int length) {
        try {
            // 最小长度检查
            if (length < 28) {
                return true; // 太小的包直接转发
            }

            // 检查IP版本
            byte firstByte = packet.get(0);
            int ipVersion = (firstByte >> 4) & 0x0F;
            if (ipVersion != 4) {
                return true; // 非IPv4直接转发
            }

            // 获取协议类型
            int protocol = packet.get(9) & 0xFF;

            // 只处理TCP和UDP，其他协议直接转发
            if (protocol != PROTOCOL_TCP && protocol != PROTOCOL_UDP) {
                return true;
            }

            // 提取目标端口进行快速判断
            int ipHeaderLength = (firstByte & 0x0F) * 4;
            if (length < ipHeaderLength + 4) {
                return true;
            }

            packet.position(ipHeaderLength + 2); // 跳过源端口
            int dstPort = packet.getShort() & 0xFFFF;

            // 重置位置
            packet.position(0);

            // 常见不需要代理的端口快速判断
            // 本地回环、局域网通信等可以直接转发
            if (isBypassPort(dstPort)) {
                return true;
            }

            // 已判定直连的连接：直接放行，跳过 parsePacket 和进程识别
            byte[] dstIpBytes = new byte[4];
            for (int i = 0; i < 4; i++) {
                dstIpBytes[i] = packet.get(16 + i);
            }
            int srcPort = packet.getShort(ipHeaderLength) & 0xFFFF;
            if (Boolean.TRUE.equals(directConnectionCache.get(
                    buildDirectKey(dstIpBytes, srcPort, dstPort)))) {
                return true;
            }

            // 如果目标地址是私有地址段，也可以考虑直接转发
            // 这里可以根据实际需求调整

            // 如果没有任何规则匹配，也可以考虑快速转发
            // 这里可以根据实际情况调整策略
            return false;

        } catch (Exception e) {
            logger.debug("快速路径判断异常，回退到完整处理", e);
            return false; // 出错时回退到完整处理
        }
    }

    /**
     * 处理数据包
     */
    private void handlePacket(ByteBuffer packet, WinDivertLibrary.WINDIVERT_ADDRESS address, int length) {
        try {
            // 保存原始状态，用于后续转发
            packet.mark();

            // 解析 IP 头和传输层头（TCP/UDP）
            PacketInfo packetInfo = parsePacket(packet, length);

            if (packetInfo == null) {
                // 不是 TCP/UDP 包，直接转发
                sendPacket(packet, address, length);
                return;
            }
            // 使用缓存的规则匹配结果（key 中包含目标地址和端口，避免不同目标共用缓存）
            String dstHost = packetInfo.dstIp.getHostString();
            long connKey = buildDirectKey(packetInfo.dstIp.getAddress().getAddress(),
                    packetInfo.srcIp.getPort(), packetInfo.dstIp.getPort());
            // 直连缓存命中：该连接已判定无需代理，直接转发，跳过进程识别与规则匹配
            if (Boolean.TRUE.equals(directConnectionCache.get(connKey))) {
                sendPacket(packet, address, length);
                return;
            }

            // 发往代理服务器自身的流量（ProxyClient 预连接池/握手连接）必须直连放行，
            // 否则会被再次 MITM，造成对代理的连接递归拦截而失败
            if (isProxyServerAddress(packetInfo.dstIp.getHostString(), packetInfo.dstIp.getPort())) {
                cacheDirectConnection(connKey);
                sendPacket(packet, address, length);
                return;
            }

            // 已建立代理会话的 TCP 连接：跳过进程识别和规则匹配，直接用会话路由
            if ("TCP".equals(packetInfo.protocol)) {
                TcpProxySession existingSession = tcpSessions.get(connKey);
                if (existingSession != null && existingSession.isClosed()) {
                    // 代理建连失败时会话已关闭并已向客户端回 RST，清除后让后续包按新连接重新判定
                    tcpSessions.remove(connKey, existingSession);
                    existingSession = null;
                }
                if (existingSession != null) {
                    handleTcpProxy(packetInfo, existingSession.getProxyClient(),
                            existingSession.getTargetHost(), existingSession.getTargetPort(),
                            packet, length, existingSession.getAppName(), address,
                            null, null);
                    return;
                }
            }

            // 获取进程ID：通过端口映射表查找
            int processId = getProcessIdByPort(packetInfo.srcIp.getPort(), packetInfo.dstIp);
            ProcessInfo procInfo = getProcessInfo(processId);
            String appName = procInfo.name;
            String appPath = procInfo.path;

            // 仅对新连接提取 HTTP URL（已建立的直连/代理连接在上面已短路，不会走到这里）
            if (packetInfo.url == null && "TCP".equals(packetInfo.protocol) && length > packetInfo.payloadStart) {
                packetInfo.url = extractHttpUrl(packet, packetInfo.payloadStart, length,
                        packetInfo.dstIp.getPort(), packetInfo.dstIp);
            }

            // 高频逐包诊断日志降到 TRACE，默认不输出；日常只保留规则命中的访问日志
            logger.trace("拦截到{}数据包：进程ID={}, 应用={}, 路径={}, URL={}",
                    packetInfo.protocol, processId, appName, appPath, packetInfo.url);
            int dstPort = packetInfo.dstIp.getPort();
            String urlPart = packetInfo.url != null ? packetInfo.url : "";
            String cacheKey = appName + "_" + appPath + "_" + urlPart + "_" + dstHost + ":" + dstPort;
            ProxyRule matchedRule = ruleMatchCache.get(cacheKey);

            if (matchedRule == null) {
                // 缓存未命中，进行规则匹配（同时按 URL、目标 IP/域名和端口匹配，
                // 非 HTTP 流量 url 为 null，目标 IP 是内网网段规则能否命中的关键）
                matchedRule = ruleMatcher.match(appName, appPath, packetInfo.url, dstHost, dstPort);

                // 更新缓存（限制缓存大小）
                if (matchedRule != null && ruleMatchCache.size() < RULE_MATCH_CACHE_MAX_SIZE) {
                    ruleMatchCache.put(cacheKey, matchedRule);
                }
            }

            if (matchedRule != null && matchedRule.getEnabled() && !JpcConstants.PROXY_DIRECT.equals(matchedRule.getProtocol())) {
                // 需要代理
                ProxyServerConfig proxyServer = findProxyServer(matchedRule);

                if (proxyServer != null && proxyServer.getEnabled()) {
                    // 规则匹配成功且确定走代理：输出访问日志（同一连接只输出一次）
                    logRuleHit(connKey, appName, dstHost, dstPort, matchedRule, proxyServer);
                    // 通过代理服务器转发（支持TCP和UDP）
                    forwardViaProxy(packetInfo, proxyServer, address, packet, length, appName, matchedRule);
                    return;
                }
            }

            // 不需要代理，缓存直连决策并直接转发
            cacheDirectConnection(connKey);
            sendPacket(packet, address, length);

        } catch (Exception e) {
            logger.error("处理数据包失败", e);
            // 出错时仍然转发数据包，避免断网
            sendPacket(packet, address, length);
        }
    }

    /**
     * 输出"规则匹配成功"的访问日志。
     * 同一连接只输出一次（UDP 无连接，按包去重），直连流量不会进入这里。
     */
    private void logRuleHit(long connKey, String appName, String dstHost, int dstPort,
                            ProxyRule rule, ProxyServerConfig proxyServer) {
        if (ruleHitLogged.putIfAbsent(connKey, Boolean.TRUE) != null) {
            return;
        }
        if (ruleHitLogged.size() > RULE_HIT_LOGGED_MAX_SIZE) {
            ruleHitLogged.clear();
        }
        String ruleDesc = (rule.getDescription() != null && !rule.getDescription().trim().isEmpty())
                ? rule.getDescription().trim()
                : rule.getAppName();
        logger.info("规则匹配成功：{} -> {}:{} 命中规则[{}] 通过 {} 代理 {}:{}",
                appName, dstHost, dstPort, ruleDesc,
                proxyServer.getProtocol(), proxyServer.getHost(), proxyServer.getPort());
    }

    /**
     * 解析数据包（支持TCP和UDP）
     */
    private PacketInfo parsePacket(ByteBuffer packet, int length) throws UnknownHostException {
        // 保存当前位置
        int originalPosition = packet.position();

        // 最小的 IP + TCP/UDP 头长度
        if (length < 28) { // 最小 IP(20) + UDP(8) 或 TCP(20)
            return null;
        }

        byte firstByte = packet.get(0);
        int ipVersion = (firstByte >> 4) & 0x0F;

        if (ipVersion != 4) {
            return null; // 只处理 IPv4
        }

        int ipHeaderLength = (firstByte & 0x0F) * 4;

        if (length < ipHeaderLength + 8) {
            return null;
        }

        // 提取源和目标地址
        packet.position(12);
        byte[] srcIp = new byte[4];
        packet.get(srcIp);

        byte[] dstIp = new byte[4];
        packet.get(dstIp);

        // 获取协议类型 (IP头的第10个字节)
        packet.position(9);
        int protocol = packet.get() & 0xFF;

        // 提取端口
        packet.position(ipHeaderLength);
        int srcPort = (packet.getShort() & 0xFFFF);
        int dstPort = (packet.getShort() & 0xFFFF);

        PacketInfo info = new PacketInfo();
        info.srcIp = new InetSocketAddress(InetAddress.getByAddress(srcIp), srcPort);
        info.dstIp = new InetSocketAddress(InetAddress.getByAddress(dstIp), dstPort);
        info.ipHeaderLength = ipHeaderLength;

        // 根据协议类型解析
        if (protocol == 6) { // TCP
            info.protocol = "TCP";

            if (length < ipHeaderLength + 20) {
                packet.position(originalPosition);
                return null;
            }

            // TCP 头部的数据偏移字段在第 12 字节的高 4 位（相对于 TCP 头部起始位置）
            // 即 IP 头后的第 12 字节
            packet.position(ipHeaderLength + 12);
            byte dataOffsetByte = packet.get();
            // 数据偏移字段占高 4 位，单位是 4 字节
            int tcpHeaderLength = ((dataOffsetByte >> 4) & 0x0F) * 4;
            
            // 验证 TCP 头部长度是否合理（最小 20 字节，最大 60 字节）
            if (tcpHeaderLength < 20 || tcpHeaderLength > 60) {
                logger.warn("TCP 头部长度异常: {} (dataOffsetByte=0x{})", 
                        tcpHeaderLength, Integer.toHexString(dataOffsetByte & 0xFF));
                packet.position(originalPosition);
                return null;
            }
            
            info.transportHeaderLength = tcpHeaderLength;
            info.payloadStart = ipHeaderLength + tcpHeaderLength;
            
            // 验证 payloadStart 是否超出数据包长度
            if (info.payloadStart > length) {
                logger.warn("TCP payloadStart 超出数据包长度: payloadStart={}, length={}", 
                        info.payloadStart, length);
                packet.position(originalPosition);
                return null;
            }

            // 提取 TCP 序号、确认号和标志位
            packet.position(ipHeaderLength + 4);
            info.tcpSeq = packet.getInt() & 0xFFFFFFFFL;
            packet.position(ipHeaderLength + 8);
            info.tcpAck = packet.getInt() & 0xFFFFFFFFL;
            packet.position(ipHeaderLength + 13);
            info.tcpFlags = packet.get() & 0xFF;

        } else if (protocol == 17) { // UDP
            info.protocol = "UDP";

            if (length < ipHeaderLength + 8) {
                packet.position(originalPosition);
                return null;
            }

            // UDP 头固定为 8 字节
            int udpHeaderLength = 8;
            info.transportHeaderLength = udpHeaderLength;
            info.payloadStart = ipHeaderLength + udpHeaderLength;
            
            // 验证 payloadStart 是否超出数据包长度
            if (info.payloadStart > length) {
                logger.warn("UDP payloadStart 超出数据包长度: payloadStart={}, length={}", 
                        info.payloadStart, length);
                packet.position(originalPosition);
                return null;
            }

            // UDP 没有 URL 概念，但可以尝试解析 DNS 等协议
            // TODO: 可以添加 DNS 解析等功能

        } else {
            // 不支持的协议
            packet.position(originalPosition);
            return null;
        }

        // 恢复原始位置
        packet.position(originalPosition);

        return info;
    }

    /**
     * 从 TCP payload 中提取 HTTP URL
     */
    private String extractHttpUrl(ByteBuffer packet, int payloadStart, int packetLength, int dstPort, InetSocketAddress dstAddress) {
        try {
            // 保存当前位置
            int originalPosition = packet.position();

            // 移动到 payload 起始位置
            packet.position(payloadStart);

            // 计算 payload 长度
            int payloadLength = packetLength - payloadStart;

            // 至少需要几个字节才能判断是否是 HTTP 请求
            if (payloadLength < 7) {
                packet.position(originalPosition);
                return null;
            }

            // 读取前几个字节，判断是否是 HTTP 方法
            byte[] methodBytes = new byte[Math.min(7, payloadLength)];
            packet.get(methodBytes);
            String methodStart = new String(methodBytes, "ASCII");

            // 检查是否是常见的 HTTP 方法
            boolean isHttpRequest = methodStart.startsWith("GET ") ||
                    methodStart.startsWith("POST ") ||
                    methodStart.startsWith("PUT ") ||
                    methodStart.startsWith("DELETE ") ||
                    methodStart.startsWith("HEAD ") ||
                    methodStart.startsWith("OPTIONS ") ||
                    methodStart.startsWith("PATCH ") ||
                    methodStart.startsWith("CONNECT ");

            if (!isHttpRequest) {
                packet.position(originalPosition);
                return null;
            }

            // 读取完整的 HTTP 请求行（直到 \r\n）
            packet.position(payloadStart);
            byte[] payload = new byte[payloadLength];
            packet.get(payload);

            String requestStr = new String(payload, "ASCII");
            int lineEnd = requestStr.indexOf("\r\n");

            if (lineEnd == -1) {
                // 尝试只找 \n
                lineEnd = requestStr.indexOf("\n");
            }

            if (lineEnd == -1) {
                packet.position(originalPosition);
                return null;
            }

            String requestLine = requestStr.substring(0, lineEnd);
            String[] parts = requestLine.split(" ");

            if (parts.length < 2) {
                packet.position(originalPosition);
                return null;
            }

            String url = parts[1];

            // 如果是 CONNECT 方法，URL 是 host:port 格式
            if ("CONNECT".equals(parts[0])) {
                String protocol = (dstPort == 443) ? "https" : "http";
                url = protocol + "://" + url;
            }
            // 如果是绝对 URL，直接使用
            else if (url.startsWith("http://") || url.startsWith("https://")) {
                // 已经是完整 URL
            }
            // 如果是相对路径，构造完整 URL
            else {
                String host = dstAddress.getHostString();
                int port = dstAddress.getPort();
                String protocol = (port == 443) ? "https" : "http";

                if ((port == 80 && "http".equals(protocol)) ||
                        (port == 443 && "https".equals(protocol))) {
                    url = protocol + "://" + host + url;
                } else {
                    url = protocol + "://" + host + ":" + port + url;
                }
            }

            logger.debug("提取到 HTTP URL: {}", url);

            // 恢复原始位置
            packet.position(originalPosition);
            return url;

        } catch (Exception e) {
            logger.debug("提取 HTTP URL 失败", e);
            return null;
        }
    }

    /**
     * 通过代理服务器转发（支持TCP和UDP）
     */
    private void forwardViaProxy(PacketInfo packetInfo, ProxyServerConfig proxyServer,
                                 WinDivertLibrary.WINDIVERT_ADDRESS address,
                                 ByteBuffer packet, int length, String appName, ProxyRule matchedRule) {
        String targetHost = packetInfo.dstIp.getHostString();
        int targetPort = packetInfo.dstIp.getPort();
        String protocol = packetInfo.protocol;

        logger.debug("通过代理转发 {} 流量: {}:{} -> {}:{}",
                protocol,
                packetInfo.srcIp.getHostString(), packetInfo.srcIp.getPort(),
                targetHost, targetPort);

        try {
            // 获取或创建代理客户端
            String proxyKey = proxyServer.getHost() + ":" + proxyServer.getPort();
            ProxyClient proxyClient = proxyClientCache.computeIfAbsent(proxyKey,
                    k -> new ProxyClient(proxyServer));

            if ("TCP".equals(protocol)) {
                // TCP 代理：建立连接并转发数据
                handleTcpProxy(packetInfo, proxyClient, targetHost, targetPort, packet, length, appName,
                        address, matchedRule, proxyServer);
            } else if ("UDP".equals(protocol)) {
                // UDP 代理：无连接，直接转发数据报
                handleUdpProxy(packetInfo, proxyClient, targetHost, targetPort, packet, length);
            }

        } catch (Exception e) {
            logger.error("创建代理连接失败", e);
            // 出错时直接转发原始数据包
            sendPacket(packet, address, length);
        }
    }

    /**
     * 处理 TCP 代理
     */
    private void handleTcpProxy(PacketInfo packetInfo, ProxyClient proxyClient,
                                String targetHost, int targetPort,
                                ByteBuffer packet, int length, String appName,
                                WinDivertLibrary.WINDIVERT_ADDRESS address,
                                ProxyRule matchedRule, ProxyServerConfig proxyServer) {
        long sessionKey = buildDirectKey(packetInfo.dstIp.getAddress().getAddress(),
                packetInfo.srcIp.getPort(), packetInfo.dstIp.getPort());
        TcpProxySession session = tcpSessions.get(sessionKey);

        int flags = packetInfo.tcpFlags;
        boolean isSyn = (flags & 0x02) != 0;
        boolean isRst = (flags & 0x04) != 0;
        boolean isFin = (flags & 0x01) != 0;
        int payloadLen = length - packetInfo.payloadStart;

        // RST：关闭会话并转发（通知对端）
        if (isRst) {
            if (session != null) {
                session.onClientRst();
                tcpSessions.remove(sessionKey);
            }
            sendPacket(packet, address, length);
            return;
        }

        // SYN：创建会话，由我们回 SYN-ACK 完成握手，不转发
        if (isSyn) {
            if (session == null) {
                long clientIsNextSeq = (packetInfo.tcpSeq + 1) & 0xFFFFFFFFL;
                // 回给客户端的包要以入站方式注入，WinDivert 要求地址里的 IfIdx 是有效网卡索引：
                // 取该连接 SYN 出站时的网卡，取不到再按路由表解析
                int inboundIfIdx = address.getIfIdx();
                if (inboundIfIdx <= 0 && packetInjector != null) {
                    inboundIfIdx = packetInjector.resolveInboundIfIdx(packetInfo.dstIp);
                }
                session = new TcpProxySession(proxyClient, packetInjector,
                        packetInfo.srcIp, packetInfo.dstIp,
                        targetHost, targetPort, appName,
                        () -> tcpSessions.remove(sessionKey),
                        clientIsNextSeq, inboundIfIdx, address.getSubIfIdx(),
                        matchedRule, proxyServer);
                tcpSessions.put(sessionKey, session);
                if (session.isClosed()) {
                    // 代理建连在 put 之前就已失败：会话已关闭并回过 RST，不能再留在表中
                    tcpSessions.remove(sessionKey, session);
                    return;
                }
            }
            // 回 SYN-ACK（SYN 重传时也重复回，保证握手可靠）
            session.replySynAck();
            return;
        }

        // 会话不存在（可能错过了 SYN），直接转发兜底
        if (session == null) {
            sendPacket(packet, address, length);
            return;
        }

        // 先处理数据（即使本包同时带 FIN，也要先把数据经代理转发出去）
        if (payloadLen > 0) {
            byte[] payload = extractPayload(packet, packetInfo);
            if (payload != null && payload.length > 0) {
                session.onClientData(packetInfo.tcpSeq, packetInfo.tcpAck, payload);
            }
        }

        // FIN：回 FIN-ACK 并关闭会话
        if (isFin) {
            session.onClientFin();
            tcpSessions.remove(sessionKey);
            return;
        }

        if (payloadLen > 0) {
            return; // 纯数据包已处理
        }

        // 纯 ACK：MITM 模式下丢弃
        session.onClientAck();
    }

    /**
     * 构建连接的 64 位键：(srcPort, dstIp, dstPort)。
     * 源 IP 是本地主机地址，对所有出站连接恒定，故省略；该三元组已能唯一标识一条连接。
     */
    private long buildDirectKey(byte[] dstIp, int srcPort, int dstPort) {
        int dstIpInt = ((dstIp[0] & 0xFF) << 24) | ((dstIp[1] & 0xFF) << 16)
                | ((dstIp[2] & 0xFF) << 8) | (dstIp[3] & 0xFF);
        return ((long) srcPort << 48) | ((dstIpInt & 0xFFFFFFFFL) << 16) | (dstPort & 0xFFFFL);
    }

    /**
     * 缓存直连决策（限制大小）。
     */
    private void cacheDirectConnection(long directKey) {
        if (directConnectionCache.size() < DIRECT_CONNECTION_CACHE_MAX_SIZE) {
            directConnectionCache.put(directKey, Boolean.TRUE);
        }
    }

    /**
     * 提取数据包中的 payload 数据
     */
    private byte[] extractPayload(ByteBuffer packet, PacketInfo packetInfo) {
        try {
            // 保存当前位置
            int originalPosition = packet.position();
            int originalLimit = packet.limit();

            // 验证 payloadStart 是否在有效范围内
            if (packetInfo.payloadStart < 0 || packetInfo.payloadStart >= originalLimit) {
                logger.warn("payloadStart 超出范围: payloadStart={}, limit={}", 
                        packetInfo.payloadStart, originalLimit);
                return null;
            }

            // 移动到 payload 起始位置
            packet.position(packetInfo.payloadStart);

            // 计算 payload 长度
            int payloadLength = packet.limit() - packetInfo.payloadStart;

            if (payloadLength <= 0) {
                packet.position(originalPosition);
                return null;
            }

            // 读取 payload 数据
            byte[] payload = new byte[payloadLength];
            packet.get(payload);

            // 恢复原始位置和限制
            packet.position(originalPosition);
            packet.limit(originalLimit);

            logger.debug("提取 payload 数据: {} bytes", payloadLength);
            return payload;

        } catch (Exception e) {
            logger.error("提取 payload 数据失败", e);
            return null;
        }
    }

    /**
     * 处理 UDP 代理
     */
    private void handleUdpProxy(PacketInfo packetInfo, ProxyClient proxyClient,
                                String targetHost, int targetPort,
                                ByteBuffer packet, int length) {
        try {
            logger.debug("UDP代理转发: {}:{} -> {}:{}",
                    packetInfo.srcIp.getHostString(), packetInfo.srcIp.getPort(),
                    targetHost, targetPort);

            // 提取 UDP payload 数据
            byte[] udpPayload = extractUdpPayload(packet, packetInfo);
            if (udpPayload == null || udpPayload.length == 0) {
                logger.warn("无法提取 UDP payload 数据");
                return;
            }

            // 获取代理服务器配置
            ProxyServerConfig proxyServer = findProxyServerForPacket(packetInfo);
            if (proxyServer == null) {
                logger.warn("未找到可用的代理服务器配置");
                return;
            }

            // 检查协议是否为 SOCKS5
            if (!JpcConstants.PROXY_SOCKS5.equalsIgnoreCase(proxyServer.getProtocol())) {
                logger.warn("UDP 代理仅支持 SOCKS5 协议，当前协议: {}", proxyServer.getProtocol());
                return;
            }

            // 获取或创建 UDP 中继管理器
            String proxyServerKey = proxyServer.getHost() + ":" + proxyServer.getPort();
            Socks5UdpRelayManager relayManager = udpRelayManagerCache.computeIfAbsent(proxyServerKey, k -> {
                Socks5UdpRelayManager manager = new Socks5UdpRelayManager(proxyServer,
                        (clientAddr, targetAddr, data) -> {
                            // 目标返回的 UDP 响应注入回原始客户端
                            if (packetInjector != null) {
                                packetInjector.injectUdp(targetAddr, clientAddr, data);
                            }
                        });
                // 异步初始化
                manager.initialize().exceptionally(ex -> {
                    logger.error("初始化 UDP 中继管理器失败", ex);
                    return null;
                });
                return manager;
            });

            // 发送 UDP 数据包
            relayManager.sendUdpPacket(packetInfo.srcIp, targetHost, targetPort, udpPayload);

            logger.debug("UDP 数据包已通过 SOCKS5 UDP ASSOCIATE 转发: {} bytes", udpPayload.length);

        } catch (Exception e) {
            logger.error("UDP代理转发异常", e);
        }
    }

    /**
     * 为数据包查找代理服务器配置
     */
    private ProxyServerConfig findProxyServerForPacket(PacketInfo packetInfo) {
        if (proxyServers == null || proxyServers.isEmpty()) {
            return null;
        }

        // 返回第一个启用的 SOCKS5 代理服务器
        for (ProxyServerConfig server : proxyServers) {
            if (server.getEnabled() && JpcConstants.PROXY_SOCKS5.equalsIgnoreCase(server.getProtocol())) {
                return server;
            }
        }

        return null;
    }

    /**
     * 提取 UDP payload 数据
     */
    private byte[] extractUdpPayload(ByteBuffer packet, PacketInfo packetInfo) {
        try {
            // 保存当前位置
            int originalPosition = packet.position();
            int originalLimit = packet.limit();

            // 验证 payloadStart 是否在有效范围内
            if (packetInfo.payloadStart < 0 || packetInfo.payloadStart >= originalLimit) {
                logger.warn("UDP payloadStart 超出范围: payloadStart={}, limit={}", 
                        packetInfo.payloadStart, originalLimit);
                return new byte[0];
            }

            // 移动到 payload 起始位置
            packet.position(packetInfo.payloadStart);

            // 计算 payload 长度
            int payloadLength = packet.limit() - packetInfo.payloadStart;

            if (payloadLength <= 0) {
                packet.position(originalPosition);
                logger.debug("UDP payload 长度为 0");
                return new byte[0];
            }

            // 读取 payload 数据
            byte[] payload = new byte[payloadLength];
            packet.get(payload);

            // 恢复原始位置和限制
            packet.position(originalPosition);
            packet.limit(originalLimit);

            logger.debug("提取 UDP payload 数据: {} bytes", payloadLength);
            return payload;

        } catch (Exception e) {
            logger.error("提取 UDP payload 数据失败", e);
            return null;
        }
    }

    /**
     * 发送数据包（重新注入网络栈）
     */
    private void sendPacket(ByteBuffer packet, WinDivertLibrary.WINDIVERT_ADDRESS address, int length) {
        // 检查句柄是否有效
        if (winDivertHandle == null) {
            logger.error("WinDivert 句柄为空，无法发送数据包");
            return;
        }

        // 验证长度参数
        if (length <= 0 || length > packet.capacity()) {
            logger.error("无效的数据包长度: {}", length);
            return;
        }
        // 提取目标 IP 用于失败日志定位；成功转发不再逐包输出，避免刷屏
        String dstIp = extractDstIp(packet);

        boolean success = instance.WinDivertSend(
                winDivertHandle,
                packet,
                length,
                sendLenHolder,
                address
        );

        if (!success) {
            int errorCode = getLastError();
            logger.error("WinDivertSend 失败 - 错误代码: {}, 错误信息: {}, 发送长度: {}, 数据包长度: {}, 目标IP: {}",
                    errorCode, getWinDivertErrorMessage(errorCode), sendLenHolder[0], length, dstIp);

            // 如果是无效句柄错误，记录详细信息
            if (errorCode == 6) {
                logger.error("WinDivert 句柄无效！句柄值: {}",
                        Pointer.nativeValue(winDivertHandle));
            }
        } else {
            // 仅在发送长度异常时告警；正常转发不输出日志（直连流量巨大，避免刷屏）
            if (sendLenHolder[0] != length) {
                logger.warn("WinDivertSend 发送长度不匹配 - 期望: {}, 实际: {}, 差值: {}, 目标IP: {}",
                        length, sendLenHolder[0], length - sendLenHolder[0], dstIp);

                // 如果发送长度小于期望长度，可能是数据包被截断
                if (sendLenHolder[0] < length) {
                    logger.error("数据包可能被截断！这可能导致网络连接问题");
                }
            }
        }
    }

    /**
     * 从数据包 IP 头中提取目标 IPv4 地址（偏移 16-19 字节）。
     * 使用绝对索引读取，不改变 buffer 的 position；非 IPv4 或长度不足时返回占位说明。
     */
    private String extractDstIp(ByteBuffer packet) {
        try {
            if (packet.limit() < 20) {
                return "非IPv4";
            }
            int ipVersion = (packet.get(0) >> 4) & 0x0F;
            if (ipVersion != 4) {
                return "非IPv4";
            }
            return (packet.get(16) & 0xFF) + "." + (packet.get(17) & 0xFF) + "."
                    + (packet.get(18) & 0xFF) + "." + (packet.get(19) & 0xFF);
        } catch (Exception e) {
            return "未知";
        }
    }

    /**
     * 读取最近一次 JNA 调用的 Windows 错误码。
     * 不能用 Kernel32.INSTANCE.GetLastError()：JNA 自身调用会覆盖线程的 last-error，
     * 必须使用 Native.getLastError() 才能拿到 WinDivert 调用产生的真实错误码。
     */
    private int getLastError() {
        return Native.getLastError();
    }

    /**
     * 获取 WinDivert 错误消息
     */
    private String getWinDivertErrorMessage(int errorCode) {
        switch (errorCode) {
            case 2:
                return "文件未找到（WinDivert.dll 或 WinDivert.sys 不存在）";
            case 3:
                return "路径未找到（WinDivert 服务 ImagePath 指向的驱动文件不存在，或驱动被安全软件拦截）";
            case 5:
                return "访问被拒绝（需要管理员权限）";
            case 87:
                return "参数错误（过滤规则语法错误或参数无效）";
            case 123:
                return "文件名、目录名或卷标语法不正确";
            case 126:
                return "模块未找到（WinDivert.dll 依赖项缺失）";
            case 127:
                return "过程入口点未找到（WinDivert.dll 版本不匹配）";
            case 577:
                return "无法加载驱动（WinDivert.sys 签名验证失败或版本不兼容）";
            case 654:
                return "驱动版本不兼容（系统已加载其他版本的 WinDivert 驱动）";
            case 997:
                return "重叠 I/O 操作正在进行中（正常情况）";
            case 998:
                return "内存访问无效";
            case 1060:
                return "WinDivert 驱动服务不存在（使用了 NO_INSTALL 标志）";
            case 1275:
                return "驱动被阻止加载（安全软件拦截或虚拟化环境不支持）";
            case 1753:
                return "Base Filtering Engine 服务被禁用";
            default:
                return "未知错误 (代码: " + errorCode + ")";
        }
    }

    /**
     * 关闭 WinDivert 句柄
     */
    private void closeWinDivert() {
        if (winDivertHandle != null && !winDivertHandle.equals(Pointer.NULL)) {
            instance.WinDivertClose(winDivertHandle);
            winDivertHandle = null;
            logger.info("WinDivert 句柄已关闭");
        }
    }

    /**
     * 关闭所有代理客户端
     */
    private void closeAllProxyClients() {
        // 关闭所有 TCP 代理会话
        tcpSessions.values().forEach(TcpProxySession::onClientRst);
        tcpSessions.clear();

        // 关闭所有 TCP 代理客户端
        proxyClientCache.values().forEach(ProxyClient::shutdown);
        proxyClientCache.clear();

        // 关闭所有 UDP 中继管理器
        udpRelayManagerCache.values().forEach(Socks5UdpRelayManager::shutdown);
        udpRelayManagerCache.clear();
    }

    /**
     * 清理所有缓存
     */
    private void clearCaches() {
        ruleMatchCache.clear();
        portProcessMap.clear();
        processInfoCache.clear();
        directConnectionCache.clear();
        logger.info("已清理所有缓存");
    }

    /**
     * 查找规则对应的代理服务器配置
     * 优先使用 proxyServerIndex（当前 UI 的配置方式），其次兼容旧的 proxyServerId（host:port），
     * 均无效时回退到第一个启用的代理服务器
     */
    private ProxyServerConfig findProxyServer(ProxyRule rule) {
        if (proxyServers == null || proxyServers.isEmpty()) {
            return null;
        }

        if (rule.getProxyServerIndex() != null && rule.getProxyServerIndex() >= 0
                && rule.getProxyServerIndex() < proxyServers.size()) {
            ProxyServerConfig server = proxyServers.get(rule.getProxyServerIndex());
            if (server != null && server.getEnabled()) {
                return server;
            }
        }

        String proxyServerId = rule.getProxyServerId();
        if (proxyServerId != null && !proxyServerId.isEmpty()) {
            for (ProxyServerConfig server : proxyServers) {
                String id = server.getHost() + ":" + server.getPort();
                if (id.equals(proxyServerId)) {
                    return server;
                }
            }
        }

        for (ProxyServerConfig server : proxyServers) {
            if (server.getEnabled() && server.isValid()) {
                return server;
            }
        }

        return null;
    }

    /**
     * 判断目标是否为代理服务器自身。
     * ProxyClient 到代理服务器的连接同样会被 WinDivert 捕获，必须直连放行，
     * 否则会被再次拦截形成递归代理；注意代理服务器 host 配置为域名时只能按字符串比较。
     */
    private boolean isProxyServerAddress(String dstHost, int dstPort) {
        if (proxyServers == null || proxyServers.isEmpty() || dstHost == null) {
            return false;
        }
        for (ProxyServerConfig server : proxyServers) {
            if (!server.getEnabled()) {
                continue;
            }
            if (server.getPort() == dstPort && server.getHost() != null
                    && server.getHost().equalsIgnoreCase(dstHost)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 根据端口信息获取进程ID
     */
    private int getProcessIdByPort(int localPort, InetSocketAddress remoteAddr) {
        // 定期更新端口映射表
        long now = System.currentTimeMillis();
        if (now - lastPortMapUpdateTime > portMapUpdateInterval) {
            updatePortProcessMap();
            lastPortMapUpdateTime = now;
        }

        String key = buildPortKey(localPort, remoteAddr);
        Integer processId = portProcessMap.get(key);
        if (processId != null && processId > 0) {
            return processId;
        }

        // 未精确命中，尝试只按本地端口模糊匹配
        processId = fuzzyMatchLocalPort(localPort);
        if (processId != null && processId > 0) {
            return processId;
        }

        // 仍未命中：用原生 GetExtendedTcpTable 立即刷新一次（替代 netstat，避免进程创建开销），
        // 加节流避免短时间大量新连接反复刷新
        if (now - lastPortMapUpdateTime > PORT_MAP_REFRESH_THROTTLE_MS) {
            updatePortProcessMap();
            lastPortMapUpdateTime = now;
            Integer freshPid = portProcessMap.get(key);
            if (freshPid != null && freshPid > 0) {
                return freshPid;
            }
        }

        return 0;
    }

    /**
     * 构建端口映射缓存键：本地端口_远程地址_远程端口
     */
    private String buildPortKey(int localPort, InetSocketAddress remoteAddr) {
        return localPort + "_" +
                remoteAddr.getAddress().getHostAddress() + "_" +
                remoteAddr.getPort();
    }

    /**
     * 仅按本地端口在映射表中模糊查找进程ID。
     */
    private Integer fuzzyMatchLocalPort(int localPort) {
        for (Map.Entry<String, Integer> entry : portProcessMap.entrySet()) {
            String[] parts = entry.getKey().split("_");
            if (parts.length >= 1) {
                try {
                    if (Integer.parseInt(parts[0]) == localPort) {
                        logger.debug("通过本地端口 {} 模糊匹配到进程ID: {}", localPort, entry.getValue());
                        return entry.getValue();
                    }
                } catch (NumberFormatException e) {
                    // 忽略解析错误
                }
            }
        }
        return null;
    }

    /**
     * 更新端口到进程的映射表
     */
    private void updatePortProcessMap() {
        try {
            // 使用 ProcessInfoUtil 获取最新的 TCP 连接信息
            List<ProcessInfoUtil.PortProcessInfo> connections =
                    ProcessInfoUtil.getTcpPortProcessMap();

            // 清空旧映射
            portProcessMap.clear();

            // 更新映射表
            for (ProcessInfoUtil.PortProcessInfo conn : connections) {
                String key = conn.getKey();
                portProcessMap.put(key, conn.processId);
            }

            logger.debug("更新端口-进程映射表完成，共 {} 条记录", portProcessMap.size());

        } catch (Exception e) {
            logger.warn("更新端口-进程映射表失败", e);
        }
    }

    /**
     * 获取进程信息（名称和路径），带缓存。
     * 只调用一次 GetModuleFileNameExW 同时得到名称和路径，避免重复打开进程句柄。
     */
    private ProcessInfo getProcessInfo(int processId) {
        if (processId <= 0) {
            return new ProcessInfo(JpcConstants.UNKNOWN_APP, "");
        }
        ProcessInfo cached = processInfoCache.get(processId);
        if (cached != null) {
            return cached;
        }
        ProcessInfo info = resolveProcessInfo(processId);
        if (processInfoCache.size() < PROCESS_INFO_CACHE_MAX_SIZE) {
            processInfoCache.put(processId, info);
        }
        return info;
    }

    private ProcessInfo resolveProcessInfo(int processId) {
        try {
            // 打开进程句柄
            WinNT.HANDLE process = Kernel32.INSTANCE.OpenProcess(
                    WinNT.PROCESS_QUERY_LIMITED_INFORMATION,
                    false,
                    processId
            );

            if (process != null && !WinNT.INVALID_HANDLE_VALUE.equals(process)) {
                try {
                    char[] pathBuffer = new char[2048];
                    int pathLength = Psapi.INSTANCE.GetModuleFileNameExW(
                            process,
                            null,  // NULL 表示主模块
                            pathBuffer,
                            pathBuffer.length
                    );

                    if (pathLength > 0) {
                        String fullPath = new String(pathBuffer, 0, pathLength);
                        // 从完整路径中提取文件名
                        int lastSlash = Math.max(fullPath.lastIndexOf('\\'), fullPath.lastIndexOf('/'));
                        String name = (lastSlash >= 0 && lastSlash < fullPath.length() - 1)
                                ? fullPath.substring(lastSlash + 1)
                                : fullPath;
                        return new ProcessInfo(name, fullPath);
                    }
                } finally {
                    Kernel32.INSTANCE.CloseHandle(process);
                }
            }
        } catch (Exception e) {
            logger.debug("获取进程信息失败: {}", processId, e);
        }

        return new ProcessInfo(JpcConstants.UNKNOWN_APP, "");
    }

    /**
     * 进程信息（名称和路径）
     */
    private static class ProcessInfo {
        final String name;
        final String path;

        ProcessInfo(String name, String path) {
            this.name = name;
            this.path = path;
        }
    }

    /**
     * 数据包信息
     */
    private static class PacketInfo {
        InetSocketAddress srcIp;
        InetSocketAddress dstIp;
        int ipHeaderLength;
        String url;  // HTTP URL（如果是HTTP请求）
        String protocol;  // 协议类型: "TCP" 或 "UDP"
        int transportHeaderLength;  // 传输层头长度（TCP或UDP）
        int payloadStart;  // payload起始位置
        int tcpFlags;      // TCP 标志位（仅 TCP）
        long tcpSeq;       // TCP 序号（仅 TCP）
        long tcpAck;       // TCP 确认号（仅 TCP）
    }
}
