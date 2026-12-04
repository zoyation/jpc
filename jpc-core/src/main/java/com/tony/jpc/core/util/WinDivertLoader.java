package com.tony.jpc.core.util;

import com.sun.jna.Native;
import com.sun.jna.platform.win32.Advapi32;
import com.sun.jna.platform.win32.Winsvc;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * WinDivert 库加载器
 *
 * 从 JAR 包中提取 WinDivert.dll 和 WinDivert64.sys 到固定目录并加载。
 * 固定目录很重要：WinDivert 驱动服务的 ImagePath 指向该 .sys 文件，
 * 如果每次运行都换一个临时目录并删除旧目录，残留服务会指向不存在的路径，
 * WinDivertOpen 会返回 ERROR_PATH_NOT_FOUND (3)。
 */
public class WinDivertLoader {

    private static final Logger logger = LoggerFactory.getLogger(WinDivertLoader.class);

    private static final String DRIVER_SERVICE_NAME = "WinDivert";

    private static volatile boolean loaded = false;
    private static File libraryDir = null;
    private static File dllFile = null;
    private static File sysFile = null;

    /**
     * 加载 WinDivert 库
     */
    public static synchronized void load() {
        if (loaded) {
            logger.debug("WinDivert 已经加载");
            // 每次启动都检查一次，避免上次失败的 WinDivertOpen 留下残留服务
            removeStaleDriverService();
            return;
        }

        try {
            libraryDir = getOrCreateLibraryDir();

            String arch = System.getProperty("os.arch").toLowerCase();
            boolean is64Bit = arch.contains("64") || arch.contains("amd64");

            String dllName = is64Bit ? "WinDivert64.dll" : "WinDivert32.dll";
            String sysName = is64Bit ? "WinDivert64.sys" : "WinDivert32.sys";

            dllFile = extractResource("/windivert/" + dllName, new File(libraryDir, "WinDivert.dll"));
            sysFile = extractResource("/windivert/" + sysName, new File(libraryDir, sysName));

            logger.info("WinDivert 文件提取完成:");
            logger.info("  DLL: {}", dllFile.getAbsolutePath());
            logger.info("  SYS: {}", sysFile.getAbsolutePath());

            // 清理上次运行残留的驱动服务，避免它指向已删除的旧路径
            removeStaleDriverService();

            addLibraryPath(libraryDir.getAbsolutePath());
            System.load(dllFile.getAbsolutePath());

            loaded = true;
            logger.info("WinDivert 库加载成功");

        } catch (Exception e) {
            logger.error("加载 WinDivert 库失败", e);
            throw new RuntimeException("加载 WinDivert 库失败", e);
        }
    }

    public static File getDllFile() {
        return dllFile;
    }

    public static File getSysFile() {
        return sysFile;
    }

    /**
     * 使用固定目录而非随机临时目录，保证驱动服务 ImagePath 在多次运行之间保持有效
     */
    private static File getOrCreateLibraryDir() throws IOException {
        File dir = new File(System.getProperty("java.io.tmpdir"), "jpc-windivert");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("无法创建 WinDivert 库目录: " + dir.getAbsolutePath());
        }
        return dir;
    }

    /**
     * 删除停止状态的残留 WinDivert 服务。
     * WinDivert 成功启动驱动后会自行删除服务；残留服务通常来自上一次失败的启动，
     * 它的 ImagePath 可能指向已经不存在的 .sys 文件，导致 WinDivertOpen 返回错误 3。
     */
    private static void removeStaleDriverService() {
        String os = System.getProperty("os.name", "").toLowerCase();
        if (!os.contains("win")) {
            return;
        }

        Winsvc.SC_HANDLE manager = null;
        Winsvc.SC_HANDLE service = null;
        try {
            manager = Advapi32.INSTANCE.OpenSCManager(null, null, Winsvc.SC_MANAGER_ALL_ACCESS);
            if (manager == null) {
                logger.warn("无法打开服务控制管理器，跳过残留服务检查，错误代码: {}", Native.getLastError());
                return;
            }

            service = Advapi32.INSTANCE.OpenService(manager, DRIVER_SERVICE_NAME, Winsvc.SERVICE_ALL_ACCESS);
            if (service == null) {
                logger.debug("WinDivert 服务不存在，无需清理");
                return;
            }

            Winsvc.SERVICE_STATUS status = new Winsvc.SERVICE_STATUS();
            if (!Advapi32.INSTANCE.QueryServiceStatus(service, status)) {
                logger.warn("查询 WinDivert 服务状态失败，错误代码: {}", Native.getLastError());
                return;
            }

            if (status.dwCurrentState == Winsvc.SERVICE_RUNNING ||
                    status.dwCurrentState == Winsvc.SERVICE_START_PENDING) {
                logger.info("WinDivert 服务正在运行，保留现有服务");
                return;
            }

            if (Advapi32.INSTANCE.DeleteService(service)) {
                logger.info("已删除残留的 WinDivert 服务，避免使用过期的驱动路径");
            } else {
                logger.warn("删除残留 WinDivert 服务失败，错误代码: {}", Native.getLastError());
            }
        } catch (Throwable t) {
            logger.warn("检查/清理 WinDivert 服务失败", t);
        } finally {
            if (service != null) {
                Advapi32.INSTANCE.CloseServiceHandle(service);
            }
            if (manager != null) {
                Advapi32.INSTANCE.CloseServiceHandle(manager);
            }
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
     * 从 JAR 资源中提取文件
     */
    private static File extractResource(String resourceName, File destFile) throws IOException {
        logger.debug("提取资源: {} -> {}", resourceName, destFile.getAbsolutePath());

        if (destFile.exists()) {
            logger.debug("目标文件已存在，跳过提取: {}", destFile.getAbsolutePath());
            return destFile;
        }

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
     * 不再删除驱动文件：残留的 WinDivert 服务可能仍引用该路径，
     * 删除它会导致下次 WinDivertOpen 报 ERROR_PATH_NOT_FOUND (3)。
     * 文件在 JVM 退出时由 deleteOnExit 清理，残留服务会在下次 load() 时被移除。
     */
    public static synchronized void cleanup() {
        logger.debug("保留 WinDivert 驱动文件，避免残留服务引用失效路径");
    }
}
