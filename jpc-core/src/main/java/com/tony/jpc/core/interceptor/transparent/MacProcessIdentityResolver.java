package com.tony.jpc.core.interceptor.transparent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;

/**
 * macOS 进程识别：用 lsof 按本地端口查持有该连接的进程。尽力而为，失败回退 unknown。
 */
public class MacProcessIdentityResolver implements ProcessIdentityResolver {

    private static final Logger logger = LoggerFactory.getLogger(MacProcessIdentityResolver.class);

    @Override
    public ProcessIdentity resolve(InetSocketAddress localAddr, InetSocketAddress originalDst) {
        if (localAddr == null) {
            return ProcessIdentity.UNKNOWN;
        }
        try {
            ProcessBuilder pb = new ProcessBuilder("lsof", "-nP", "-iTCP:" + localAddr.getPort(),
                    "-sTCP:ESTABLISHED", "-F", "pcn");
            pb.redirectErrorStream(true);
            Process process = pb.start();
            String pid = null;
            String name = null;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("p")) {
                        pid = line.substring(1);
                    } else if (line.startsWith("c")) {
                        name = line.substring(1);
                        break;
                    }
                }
            }
            process.waitFor();
            if (name == null || name.isEmpty()) {
                return ProcessIdentity.UNKNOWN;
            }
            return new ProcessIdentity(name, null, pid);
        } catch (Exception e) {
            logger.debug("macOS 进程识别失败: {}", localAddr, e);
            return ProcessIdentity.UNKNOWN;
        }
    }
}
