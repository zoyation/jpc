package com.tony.jpc.core.interceptor.transparent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * Linux 进程识别：由本地源端口在 /proc/net/tcp 找到 socket inode，
 * 再遍历 /proc/<pid>/fd 反查 pid，读取 cmdline/exe/status。尽力而为，失败回退 unknown。
 */
public class LinuxProcessIdentityResolver implements ProcessIdentityResolver {

    private static final Logger logger = LoggerFactory.getLogger(LinuxProcessIdentityResolver.class);

    @Override
    public ProcessIdentity resolve(InetSocketAddress localAddr, InetSocketAddress originalDst) {
        if (localAddr == null) {
            return ProcessIdentity.UNKNOWN;
        }
        try {
            String inode = findSocketInode(localAddr.getPort());
            if (inode == null) {
                return ProcessIdentity.UNKNOWN;
            }
            String pid = findPidByInode(inode);
            if (pid == null) {
                return ProcessIdentity.UNKNOWN;
            }
            return readProcessInfo(pid);
        } catch (Exception e) {
            logger.debug("Linux 进程识别失败: {}", localAddr, e);
            return ProcessIdentity.UNKNOWN;
        }
    }

    /** 在 /proc/net/tcp 与 tcp6 中按本地端口找 socket inode */
    private String findSocketInode(int port) throws IOException {
        String hexPort = String.format("%04X", port);
        for (String table : new String[]{"/proc/net/tcp", "/proc/net/tcp6"}) {
            Path path = Paths.get(table);
            if (!Files.exists(path)) {
                continue;
            }
            List<String> lines = Files.readAllLines(path, StandardCharsets.US_ASCII);
            for (int i = 1; i < lines.size(); i++) {
                String[] cols = lines.get(i).trim().split("\\s+");
                if (cols.length < 10) {
                    continue;
                }
                String local = cols[1];
                int colon = local.lastIndexOf(':');
                if (colon >= 0 && local.substring(colon + 1).equalsIgnoreCase(hexPort)) {
                    return cols[9];
                }
            }
        }
        return null;
    }

    /** 遍历 /proc/<pid>/fd 找到指向 socket:[inode] 的进程 */
    private String findPidByInode(String inode) {
        String target = "socket:[" + inode + "]";
        File[] pids = new File("/proc").listFiles(File::isDirectory);
        if (pids == null) {
            return null;
        }
        for (File pidDir : pids) {
            if (!pidDir.getName().matches("\\d+")) {
                continue;
            }
            File[] fds = new File(pidDir, "fd").listFiles();
            if (fds == null) {
                continue;
            }
            for (File fd : fds) {
                try {
                    if (target.equals(Files.readSymbolicLink(fd.toPath()).toString())) {
                        return pidDir.getName();
                    }
                } catch (IOException ignored) {
                    // 进程退出或权限不足，跳过
                }
            }
        }
        return null;
    }

    private ProcessIdentity readProcessInfo(String pid) {
        String name = null;
        try {
            byte[] cmdline = Files.readAllBytes(Paths.get("/proc", pid, "cmdline"));
            String first = new String(cmdline, StandardCharsets.UTF_8).split("\0", 2)[0];
            name = new File(first).getName();
        } catch (IOException ignored) {
            // 忽略
        }
        String path = null;
        try {
            path = Files.readSymbolicLink(Paths.get("/proc", pid, "exe")).toString();
        } catch (IOException ignored) {
            // 忽略
        }
        String uid = null;
        try {
            for (String line : Files.readAllLines(Paths.get("/proc", pid, "status"), StandardCharsets.US_ASCII)) {
                if (line.startsWith("Uid:")) {
                    uid = line.substring(4).trim().split("\\s+")[0];
                    break;
                }
            }
        } catch (IOException ignored) {
            // 忽略
        }
        return new ProcessIdentity(name == null || name.isEmpty() ? "unknown" : name, path, uid);
    }
}
