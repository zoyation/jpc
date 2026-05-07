# JPC Proxy Client

高性能代理客户端，支持多操作系统网络拦截和代理转发。

## 功能特性

- 🚀 基于 Netty 和 Vert.x 的高性能网络处理
- 🌐 支持 SOCKS5、SOCKS4、HTTP、HTTPS 代理协议
- 💻 跨平台支持（Windows、Linux、macOS）
- 🎯 按应用名称配置代理规则
- 📊 实时流量监控
- 🖥️ Web 配置界面
- 🔧 可安装为系统服务并自启动

## 模块结构

```
jpc/
├── jpc-common      # 公共模块（工具类、常量、模型）
├── jpc-core        # 核心拦截模块（网络层请求拦截）
├── jpc-server      # 服务模块（配置管理、Web 服务）
└── jpc-distribution # 打包分发模块
```

## 快速开始

### 前置要求

- JDK 17+
- Node.js 18+
- Maven 3.6+

### 构建项目

```bash
mvn clean install
```

### 运行应用

**开发模式：**
```bash
cd jpc/jpc-server
mvn exec:java -Dexec.mainClass="com.tony.jpc.server.JpcServerApplication"
```

**生产模式（打包后）：**
```bash
# Windows
jpc-distribution/target/jpc-1.0.0/bin/jpc.exe start

# Linux/macOS
./jpc-distribution/target/jpc-1.0.0/bin/jpc start
```

### 安装为系统服务

**Windows:**
```bash
jpc.exe install-service
```

**Linux:**
```bash
sudo ./jpc install-service
```

**macOS:**
```bash
sudo ./jpc install-service
```

## 访问配置界面

启动后访问：http://localhost:8080

## 技术栈

- **后端框架**: Netty 4.1, Vert.x 4.5
- **前端框架**: Vue 3 + Vite
- **构建工具**: Maven
- **日志框架**: Logback
- **工具库**: Guava, Apache Commons

## License

MIT License
