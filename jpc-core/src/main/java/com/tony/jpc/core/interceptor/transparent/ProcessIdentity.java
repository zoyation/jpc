package com.tony.jpc.core.interceptor.transparent;

/**
 * 发起连接的进程信息（尽力而为，可能为空）。
 */
public class ProcessIdentity {

    public static final ProcessIdentity UNKNOWN = new ProcessIdentity("unknown", null, null);

    private final String name;
    private final String path;
    private final String userId;

    public ProcessIdentity(String name, String path, String userId) {
        this.name = name;
        this.path = path;
        this.userId = userId;
    }

    public String getName() {
        return name;
    }

    public String getPath() {
        return path;
    }

    public String getUserId() {
        return userId;
    }
}
