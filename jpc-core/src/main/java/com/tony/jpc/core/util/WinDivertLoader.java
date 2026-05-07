package com.tony.jpc.core.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * WinDivert 库加载器
 * 
 * 从 JAR 包中提取 WinDivert.dll 和 WinDivert64.sys 到临时目录并加载
 */
public class WinDivertLoader {
    
    private static final Logger logger = LoggerFactory.getLogger(WinDivertLoader.class);
    
    private static volatile boolean loaded = false;
    private static File tempDir = null;
    
    /**
     * 加载 WinDivert 库
     */
    public static synchronized void load() {
        if (loaded) {
            logger.debug("WinDivert 已经加载");
            return;
        }
        
        try {
            // 创建临时目录
            tempDir = createTempDirectory();
            
            // 提取 DLL 文件
            String arch = System.getProperty("os.arch").toLowerCase();
            boolean is64Bit = arch.contains("64") || arch.contains("amd64");
            
            String dllName = is64Bit ? "WinDivert64.dll" : "WinDivert32.dll";
            String sysName = is64Bit ? "WinDivert64.sys" : "WinDivert32.sys";
            
            File dllFile = extractResource("/windivert/" + dllName, new File(tempDir, "WinDivert.dll"));
            File sysFile = extractResource("/windivert/" + sysName, new File(tempDir, sysName));
            
            logger.info("WinDivert 文件提取完成:");
            logger.info("  DLL: {}", dllFile.getAbsolutePath());
            logger.info("  SYS: {}", sysFile.getAbsolutePath());
            
            // 方法1：将临时目录添加到系统路径，这样 Native.load 就能找到 DLL
            addLibraryPath(tempDir.getAbsolutePath());
            
            // 方法2：同时使用 System.load 确保 DLL 被加载到 JVM
            System.load(dllFile.getAbsolutePath());
            
            loaded = true;
            logger.info("WinDivert 库加载成功");
            
        } catch (Exception e) {
            logger.error("加载 WinDivert 库失败", e);
            throw new RuntimeException("加载 WinDivert 库失败", e);
        }
    }
    
    /**
     * 动态添加库搜索路径
     * 这样 JNA 的 Native.load 就能找到临时目录中的 DLL
     */
    private static void addLibraryPath(String path) {
        try {
            // 获取 java.library.path 字段
            java.lang.reflect.Field field = ClassLoader.class.getDeclaredField("usr_paths");
            field.setAccessible(true);
            
            // 获取当前路径数组
            String[] paths = (String[]) field.get(null);
            
            // 检查路径是否已存在
            for (String p : paths) {
                if (p.equals(path)) {
                    logger.debug("库路径已存在: {}", path);
                    return;
                }
            }
            
            // 创建新数组并添加路径
            String[] newPaths = new String[paths.length + 1];
            System.arraycopy(paths, 0, newPaths, 0, paths.length);
            newPaths[paths.length] = path;
            
            // 更新字段
            field.set(null, newPaths);
            
            logger.debug("已添加库搜索路径: {}", path);
        } catch (Exception e) {
            logger.warn("无法动态添加库路径，JNA 可能无法自动找到 DLL: {}", e.getMessage());
        }
    }
    
    /**
     * 创建临时目录
     */
    private static File createTempDirectory() throws IOException {
        File tempDir = File.createTempFile("windivert-", "");
        tempDir.delete();
        tempDir.mkdirs();
        tempDir.deleteOnExit();
        return tempDir;
    }
    
    /**
     * 从 JAR 资源中提取文件
     */
    private static File extractResource(String resourceName, File destFile) throws IOException {
        logger.debug("提取资源: {} -> {}", resourceName, destFile.getAbsolutePath());
        
        try (InputStream in = WinDivertLoader.class.getResourceAsStream(resourceName)) {
            if (in == null) {
                throw new IOException("资源不存在: " + resourceName);
            }
            
            try (FileOutputStream out = new FileOutputStream(destFile)) {
                byte[] buffer = new byte[8192];
                int bytesRead;
                
                while ((bytesRead = in.read(buffer)) != -1) {
                    out.write(buffer, 0, bytesRead);
                }
                out.flush();
            }
        }
        
        destFile.deleteOnExit();
        logger.debug("资源提取成功: {}", destFile.getAbsolutePath());
        return destFile;
    }
    

    /**
     * 清理临时文件
     */
    public static synchronized void cleanup() {
        if (tempDir != null && tempDir.exists()) {
            deleteDirectory(tempDir);
            tempDir = null;
            loaded = false;
            logger.info("WinDivert 临时文件已清理");
        }
    }
    
    /**
     * 递归删除目录
     */
    private static void deleteDirectory(File dir) {
        File[] files = dir.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.isDirectory()) {
                    deleteDirectory(file);
                } else {
                    file.delete();
                }
            }
        }
        dir.delete();
    }
}
