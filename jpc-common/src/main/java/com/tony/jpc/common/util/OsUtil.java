package com.tony.jpc.common.util;

import com.tony.jpc.common.constant.JpcConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 操作系统工具类
 */
public class OsUtil {

    private static final Logger logger = LoggerFactory.getLogger(OsUtil.class);
    
    private static final String OS_NAME = System.getProperty("os.name").toLowerCase();
    
    /**
     * 判断当前操作系统类型
     */
    public static String getOsType() {
        if (OS_NAME.contains("win")) {
            return JpcConstants.OS_WINDOWS;
        } else if (OS_NAME.contains("mac")) {
            return JpcConstants.OS_MAC;
        } else if (OS_NAME.contains("linux")) {
            return JpcConstants.OS_LINUX;
        } else {
            logger.warn("未识别的操作系统：{}, 默认使用 Linux", OS_NAME);
            return JpcConstants.OS_LINUX;
        }
    }
    
    /**
     * 是否为 Windows 系统
     */
    public static boolean isWindows() {
        return OS_NAME.contains("win");
    }
    
    /**
     * 是否为 macOS 系统
     */
    public static boolean isMac() {
        return OS_NAME.contains("mac");
    }
    
    /**
     * 是否为 Linux 系统
     */
    public static boolean isLinux() {
        return OS_NAME.contains("linux");
    }
    
    /**
     * 获取操作系统架构
     */
    public static String getOsArch() {
        return System.getProperty("os.arch");
    }
    
    /**
     * 获取操作系统版本
     */
    public static String getOsVersion() {
        return System.getProperty("os.version");
    }
    
    /**
     * 获取 Java 版本
     */
    public static String getJavaVersion() {
        return System.getProperty("java.version");
    }
    
    /**
     * 获取用户主目录
     */
    public static String getUserHome() {
        return System.getProperty("user.home");
    }
    
    /**
     * 获取当前工作目录
     */
    public static String getUserDir() {
        return System.getProperty("user.dir");
    }
    
    /**
     * 获取临时目录
     */
    public static String getTempDir() {
        return System.getProperty("java.io.tmpdir");
    }
}
