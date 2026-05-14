# JRP P2P 打洞功能说明

## 概述

JPC 现已支持 JRP P2P 代理协议，通过 WebSocket 信令服务器实现 NAT 穿透和 P2P 直连通信。

## 功能特性

### ✅ 已实现功能

1. **前端支持**
   - 代理服务器配置页面新增 `JRP_P2P` 协议选项
   - 强制启用用户名密码认证（用于打洞身份验证）
   - 自动填充认证字段

2. **后端核心组件**
   - `JrpP2PMessage`: P2P 消息协议定义
   - `JrpP2PClient`: P2P 客户端，管理 WebSocket 信令连接
   - `P2PConnection`: 单个 P2P 连接管理器，支持 TCP/UDP
   - `ProxyClient` 集成 JRP P2P 协议支持

3. **协议支持**
   - SOCKS5 UDP ASSOCIATE（已完成）
   - JRP P2P 基础框架（已搭建）

### 🚧 待完善功能

1. **P2P Channel 包装**
   - 需要将 `P2PConnection` 包装成 Netty `Channel` 接口
   - 实现数据的双向传输

2. **中继模式回退**
   - 当 P2P 打洞失败时，自动回退到中继模式
   - 通过信令服务器转发数据

3. **信令服务器**
   - 需要独立的 JRP 信令服务器实现
   - 负责客户端注册、认证、地址交换

4. **UDP 打洞优化**
   - UDP 孔洞保持（定期发送心跳）
   - 对称 NAT 处理

5. **安全性增强**
   - Token 加密传输
   - 连接超时控制
   - 重连机制

## 架构设计

```
┌─────────────┐                    ┌──────────────┐                    ┌─────────────┐
│  Client A   │                    │ Signaling    │                    │  Client B   │
│             │◄─── WebSocket ────►│   Server     │◄─── WebSocket ────►│             │
│  (NAT A)    │                    │              │                    │  (NAT B)    │
└──────┬──────┘                    └──────┬───────┘                    └──────┬──────┘
       │                                  │                                   │
       │         1. 认证 & 注册            │                                   │
       │─────────────────────────────────►│                                   │
       │                                  │         1. 认证 & 注册             │
       │                                  │◄──────────────────────────────────│
       │                                  │                                   │
       │         2. 请求打洞 (Peer B)      │                                   │
       │─────────────────────────────────►│                                   │
       │                                  │      3. 转发地址信息               │
       │                                  │──────────────────────────────────►│
       │                                  │                                   │
       │         4. 返回 Peer B 地址       │                                   │
       │◄─────────────────────────────────│                                   │
       │                                  │         5. 返回 Peer A 地址        │
       │                                  │◄──────────────────────────────────│
       │                                  │                                   │
       │◄══════════ P2P Direct Connection ═══════════════════════════════════►│
       │              (TCP/UDP Hole Punching)                                 │
       └──────────────────────────────────────────────────────────────────────┘
```

## 使用示例

### 前端配置

1. 进入"代理配置管理"页面
2. 点击"添加代理服务器"
3. 选择协议类型：`JRP_P2P`
4. 填写信令服务器地址和端口
5. 输入用户名和密码（用于身份验证）
6. 保存配置

### 后端使用

```java
// 创建代理服务器配置
ProxyServerConfig config = new ProxyServerConfig();
config.setHost("signaling.example.com");
config.setPort(8443);
config.setProtocol("JRP_P2P");
config.setUsername("client_a");
config.setPassword("secret_token");
config.setEnabled(true);

// 创建代理客户端
ProxyClient client = new ProxyClient(config);

// 连接到目标（自动进行 P2P 打洞）
CompletableFuture<Channel> future = client.connect("client_b", 8080);

future.thenAccept(channel -> {
    // P2P 连接建立成功，可以开始传输数据
    ByteBuf data = channel.alloc().buffer();
    data.writeBytes("Hello P2P!".getBytes());
    channel.writeAndFlush(data);
}).exceptionally(ex -> {
    // P2P 连接失败，可能需要回退到中继模式
    logger.error("P2P 连接失败", ex);
    return null;
});
```

## 技术细节

### 消息协议

```json
{
  "type": "HOLE_PUNCH_REQUEST",
  "clientId": "client_a",
  "peerId": "client_b",
  "protocol": "TCP",
  "timestamp": 1234567890
}
```

### 打洞流程

1. **认证阶段**: 客户端通过 WebSocket 连接到信令服务器，发送用户名密码进行认证
2. **地址交换**: 客户端 A 请求与客户端 B 建立 P2P 连接，信令服务器交换双方的公网地址
3. **孔洞建立**: 双方同时向对方的公网地址发送数据包，在各自的 NAT 上打开孔洞
4. **直连测试**: 尝试直接连接，如果成功则建立 P2P 通道
5. **回退中继**: 如果直连失败，通过信令服务器中继数据

## 注意事项

1. **NAT 类型限制**: 
   - Full Cone NAT: 最容易穿透
   - Restricted Cone NAT: 可以穿透
   - Port Restricted Cone NAT: 可以穿透
   - Symmetric NAT: 较难穿透，可能需要中继

2. **防火墙配置**: 确保允许出站 TCP/UDP 连接

3. **性能考虑**: 
   - P2P 直连延迟最低
   - 中继模式会增加延迟和带宽消耗

4. **安全性**: 
   - 建议使用 WSS (WebSocket Secure)
   - 定期更换认证令牌

## 后续计划

- [ ] 实现完整的 P2P Channel 包装
- [ ] 添加中继模式支持
- [ ] 开发独立信令服务器
- [ ] 支持多人 P2P 组网
- [ ] 添加流量统计和监控
- [ ] 优化 NAT 穿透算法

## 相关文档

- [SOCKS5 协议规范](https://datatracker.ietf.org/doc/html/rfc1928)
- [WebSocket 协议](https://datatracker.ietf.org/doc/html/rfc6455)
- [NAT 穿透技术](https://en.wikipedia.org/wiki/Hole_punching_(networking))
