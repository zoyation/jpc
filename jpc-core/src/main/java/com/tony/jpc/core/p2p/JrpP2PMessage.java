package com.tony.jpc.core.p2p;

/**
 * JRP P2P 打洞消息协议
 */
public class JrpP2PMessage {
    
    /**
     * 消息类型
     */
    public enum MessageType {
        // 认证请求
        AUTH_REQUEST,
        // 认证响应
        AUTH_RESPONSE,
        // 打洞请求（交换地址信息）
        HOLE_PUNCH_REQUEST,
        // 打洞响应
        HOLE_PUNCH_RESPONSE,
        // 直连测试
        DIRECT_CONNECT_TEST,
        // 直连成功
        DIRECT_CONNECT_SUCCESS,
        // 回退到中继
        RELAY_FALLBACK,
        // 心跳
        HEARTBEAT,
        // 关闭连接
        CLOSE
    }
    
    private MessageType type;
    private String clientId;      // 客户端ID（用户名）
    private String token;         // 认证令牌（密码）
    private String peerId;        // 对端客户端ID
    private String address;       // IP地址
    private int port;             // 端口
    private String protocol;      // 协议类型（TCP/UDP）
    private long timestamp;       // 时间戳
    private String data;          // 附加数据
    
    public JrpP2PMessage() {
        this.timestamp = System.currentTimeMillis();
    }
    
    public JrpP2PMessage(MessageType type) {
        this.type = type;
        this.timestamp = System.currentTimeMillis();
    }
    
    // Getters and Setters
    public MessageType getType() {
        return type;
    }
    
    public void setType(MessageType type) {
        this.type = type;
    }
    
    public String getClientId() {
        return clientId;
    }
    
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }
    
    public String getToken() {
        return token;
    }
    
    public void setToken(String token) {
        this.token = token;
    }
    
    public String getPeerId() {
        return peerId;
    }
    
    public void setPeerId(String peerId) {
        this.peerId = peerId;
    }
    
    public String getAddress() {
        return address;
    }
    
    public void setAddress(String address) {
        this.address = address;
    }
    
    public int getPort() {
        return port;
    }
    
    public void setPort(int port) {
        this.port = port;
    }
    
    public String getProtocol() {
        return protocol;
    }
    
    public void setProtocol(String protocol) {
        this.protocol = protocol;
    }
    
    public long getTimestamp() {
        return timestamp;
    }
    
    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }
    
    public String getData() {
        return data;
    }
    
    public void setData(String data) {
        this.data = data;
    }
    
    @Override
    public String toString() {
        return "JrpP2PMessage{" +
                "type=" + type +
                ", clientId='" + clientId + '\'' +
                ", peerId='" + peerId + '\'' +
                ", address='" + address + '\'' +
                ", port=" + port +
                ", protocol='" + protocol + '\'' +
                '}';
    }
}
