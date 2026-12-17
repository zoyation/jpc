package com.tony.jpc.core.interceptor.transparent;

import io.netty.buffer.ByteBuf;

import java.nio.charset.StandardCharsets;

/**
 * 从首个请求数据包的 TLS ClientHello(SNI) 或 HTTP Host/CONNECT 中提取域名，
 * 用于 REDIRECT 后只剩 IP 时仍能按域名规则匹配。
 */
public final class DomainExtractor {

    private DomainExtractor() {
    }

    public static String extract(ByteBuf buf) {
        byte[] data = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), data);
        String sni = extractSni(data);
        return sni != null ? sni : extractHttpHost(data);
    }

    /** 解析 TLS ClientHello 的 server_name 扩展 */
    private static String extractSni(byte[] d) {
        try {
            if (d.length < 43 || (d[0] & 0xFF) != 0x16 || (d[5] & 0xFF) != 0x01) {
                return null;
            }
            int p = 43; // 5(record头)+4(handshake头)+2(version)+32(random)
            int sessionIdLen = d[p++] & 0xFF;
            p += sessionIdLen;
            if (p + 2 > d.length) {
                return null;
            }
            int cipherLen = ((d[p] & 0xFF) << 8) | (d[p + 1] & 0xFF);
            p += 2 + cipherLen;
            if (p >= d.length) {
                return null;
            }
            int compressionLen = d[p++] & 0xFF;
            p += compressionLen;
            if (p + 2 > d.length) {
                return null;
            }
            int extLen = ((d[p] & 0xFF) << 8) | (d[p + 1] & 0xFF);
            p += 2;
            int end = Math.min(d.length, p + extLen);
            while (p + 4 <= end) {
                int type = ((d[p] & 0xFF) << 8) | (d[p + 1] & 0xFF);
                int len = ((d[p + 2] & 0xFF) << 8) | (d[p + 3] & 0xFF);
                p += 4;
                if (type == 0x0000 && len >= 5 && p + len <= d.length) {
                    int listLen = ((d[p] & 0xFF) << 8) | (d[p + 1] & 0xFF);
                    int q = p + 2;
                    if (q + 3 <= p + len) {
                        int nameType = d[q] & 0xFF;
                        int nameLen = ((d[q + 1] & 0xFF) << 8) | (d[q + 2] & 0xFF);
                        if (nameType == 0 && nameLen > 0 && q + 3 + nameLen <= d.length) {
                            return new String(d, q + 3, nameLen, StandardCharsets.US_ASCII);
                        }
                    }
                }
                p += len;
            }
        } catch (Exception ignored) {
            // 非 TLS 或解析异常，回退到 HTTP
        }
        return null;
    }

    /** 解析 HTTP CONNECT 或 Host 头 */
    private static String extractHttpHost(byte[] d) {
        try {
            String text = new String(d, 0, Math.min(d.length, 8192), StandardCharsets.ISO_8859_1);
            String connect = prefixValue(text, "CONNECT ");
            if (connect != null) {
                int sp = connect.indexOf(' ');
                String target = sp > 0 ? connect.substring(0, sp) : connect;
                int colon = target.lastIndexOf(':');
                return colon > 0 ? target.substring(0, colon) : target;
            }
            String host = prefixValue(text, "Host:");
            if (host != null) {
                host = host.trim();
                int colon = host.lastIndexOf(':');
                return colon > 0 ? host.substring(0, colon) : host;
            }
        } catch (Exception ignored) {
            // 忽略
        }
        return null;
    }

    private static String prefixValue(String text, String prefix) {
        int idx = text.indexOf(prefix);
        if (idx < 0) {
            return null;
        }
        return text.substring(idx + prefix.length()).trim();
    }
}
