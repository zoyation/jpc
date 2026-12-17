# JPC Proxy Client

高性能代理客户端，支持多操作系统网络拦截与代理转发。

## 功能特性

- 🚀 基于 Netty 和 Vert.x 的高性能网络处理
- 🌐 支持 SOCKS5、SOCKS4、HTTP、HTTPS 上游代理协议
- 💻 跨平台：Windows（WinDivert 内核级拦截）、Linux/macOS（本地透明代理）
- 🎯 按应用名称或目标地址（IP / CIDR / 域名 / 通配符 / 端口范围）配置代理规则
- 📊 实时流量监控：连接信息、连接统计、连接日志
- 📝 规则命中日志：只记录成功命中规则并走代理的访问，直连流量不刷屏
- 🖥️ Web 配置界面
- 🔧 可安装为系统服务并自启动

## 模块结构

```
jpc/
├── jpc-common       # 公共模块（工具类、常量、模型）
├── jpc-core         # 核心拦截模块（网络拦截、规则匹配、代理转发、流量统计）
├── jpc-server       # 服务模块（配置管理、Web 服务、监控数据接口）
├── jpc-web          # 前端模块（Vue 3 + Vite，构建产物输出到 jpc-server 的 resources/web）
└── jpc-distribution # 打包分发模块
```

## 平台代理模式

| 平台 | 拦截机制 | 按应用匹配 | UDP | 权限要求 |
|------|----------|-----------|-----|----------|
| Windows | WinDivert 内核抓包 + 用户态 TCP MITM | 进程名（精确） | 支持 | 管理员 |
| Linux | iptables `REDIRECT` → 本地透明代理端口 | 尽力而为（UID + `/proc`） | 暂不支持 | root |
| macOS | PF `divert-to` → 本地透明代理端口 | 尽力而为（`lsof`） | 暂不支持 | root |

Linux/macOS 采用「本地透明代理」方案：防火墙把目标流量重定向到本地 Netty 代理端口，由共享层完成规则决策、上游转发与流量统计。由于 `iptables -m owner` 只能按 UID 匹配、PF 无法按进程匹配，这三个平台**以目标地址匹配为主**，应用维度尽可能识别。HTTPS 经重定向后通常只剩目标 IP，按域名匹配依赖 TLS SNI 或上游 SOCKS5 远程 DNS。

两个平台拦截器均支持规则热更新；停止时会清理防火墙规则，避免遗留断网配置。

## 快速开始

### 前置要求

- JDK 17+
- Node.js 18+（仅前端开发/构建需要，Maven 会自动安装）
- Maven 3.6+

### 构建项目

```bash
mvn clean install
```

`jpc-server` 的 `frontend-maven-plugin` 会在构建时自动执行 `npm ci` 与 `npm run build`，将前端产物输出到 `jpc-server/src/main/resources/web`，随服务端 jar 一起打包。跳过前端构建可加 `-Dskip.frontend=true`。

### 运行应用

**开发模式：**
```bash
cd jpc-server
mvn exec:java -Dexec.mainClass="com.tony.jpc.server.JpcServerApplication"
```

**生产模式（解压分发包后，在 `jpc-1.0.0/bin/` 目录）：**

```bash
# Windows（需管理员权限）
jpc.bat start

# Linux / macOS（需 root 权限）
sudo ./jpc.sh start
```

使用「自带 JRE 的便携包」时无需设置 `JAVA_HOME`：启动脚本会优先使用同包 `jre/` 目录下的 Java；只有该目录缺失时才回退到 `JAVA_HOME` 或 PATH。

> Linux/macOS 的 `jpc.sh` 已内置 `--add-opens java.base/sun.nio.ch=ALL-UNNAMED` 等 JVM 参数，用于反射获取 socket 文件描述符（读取 `SO_ORIGINAL_DST` / `getsockname`）。若通过 IDE 直接启动主类，需手动添加相同参数。

### 安装为系统服务

```bash
# Windows（管理员）
jpc-admin.bat install-service

# Linux
sudo ./jpc.sh install-service

# macOS
sudo ./jpc.sh install-service
```

## 配置说明

配置文件位于 `conf/jpc-config.json`：

| 字段 | 说明 |
|------|------|
| `webPort` | Web 管理界面端口 |
| `proxyPort` | 本地透明代理监听端口（Linux/macOS 防火墙重定向目标，默认 `8888`） |
| `proxyServers` | 上游代理服务器列表（地址、端口、协议、认证、连接池） |
| `rules` | 代理规则列表 |

单条代理规则的主要字段：`appName` / `appPath`（应用匹配）、`targetHosts`（IP、CIDR、域名、通配符，逗号分隔）、`targetPorts`（端口/范围）、`action`（`PROXY` / `DIRECT` / `BLOCK`）、`protocol`（上游协议）、`proxyServerIndex`、`priority`、`enabled`、`description`（描述会作为连接日志中的规则名）。

## 流量监控

启动后访问：`http://localhost:<webPort>/jpc/`（默认配置为 `http://localhost:8080/jpc/`），进入「流量监控」页。

- **实时统计**：总连接数、活跃连接、失败连接、总请求数、总上传、总下载
- **连接信息**：应用、目标地址、时间、状态（连接中/活跃/已关闭/失败）、命中规则、代理服务器与协议、发送/接收流量、持续时间，支持活跃/历史连接切换
- **连接日志**：形如
  `[12.17 12:45:39] msedge.exe -> 192.168.1.34:8000 open through proxy 180.76.239.81:1080 SOCKS5`
- **应用流量**：按应用汇总的请求数、上下行流量、活跃连接

页面默认每 3 秒自动刷新，可开关；也可手动刷新或清空全部统计与连接数据。

后端聚合接口：`GET /jpc/api/traffic/realtime`，返回 `stats`、`apps`、`connectionStats`、`connections`、`recentConnections`、`logs`。

## 打包分发

### 方式一：通用分发包（需本机已安装 Java）

```bash
mvn clean package
```

产物：`jpc-distribution/target/jpc-distribution-1.0.0-distribution.zip`，解压后包含 `bin/`（启动脚本）、`conf/`（配置）、`lib/`（依赖与 jar）、`docs/`（README）。运行需设置 `JAVA_HOME` 或 PATH 中有 `java`。

### 方式二：自带 JRE 的便携包（无需安装 Java）

在**目标平台**上运行打包脚本，脚本会用 `jlink` 裁剪出运行时并放入分发包的 `jre/` 文件夹，启动脚本会优先使用它：

```bash
# Windows（生成 exe 与自带 JRE 的便携包）
jpc-distribution/scripts/package.ps1

# Linux（同时生成 .deb 与自带 JRE 的便携包，需 dpkg/fakeroot）
jpc-distribution/scripts/package.sh --deb

# macOS（同时生成 .dmg 与自带 JRE 的便携包）
jpc-distribution/scripts/package.sh --dmg
```

产物位于 `jpc-distribution/target/dist/`：

| 产物 | 说明 |
|------|------|
| `JPC/`（或 `JPC.app/`） | `jpackage` 生成的免安装应用目录，含原生启动器与内置运行时 |
| `JPC-1.0.0-<平台>.tar.gz` / `JPC-1.0.0-win.zip` | 上述目录的压缩包 |
| `JPC-1.0.0-<平台>-with-jre.zip` | **便携包**：`bin/` + `conf/` + `lib/` + `jre/` + `docs/` + `log/`，用脚本启动，无需安装 Java |
| `JPC-1.0.0.exe` / `.deb` / `.dmg` | 可选系统安装包（需 WiX / dpkg / 对应系统工具） |

> **平台限制**：`jlink` 生成的运行时与操作系统/CPU 架构绑定，无法在单一机器上生成其它平台的 JRE。因此便携包需要在对应平台上打包，产物名中的 `<平台>` 即表示该平台（如 `linux`、`darwin`、`win`）。

> 注意：解压后的 `*.sh` 脚本必须使用 LF 行尾；若为 CRLF，Linux 会报 `bad interpreter: /bin/bash^M`。分发包中已按 LF 打包。

## 技术栈

- **后端框架**: Netty 4.2, Vert.x 5.0
- **前端框架**: Vue 3 + Vite
- **构建工具**: Maven + frontend-maven-plugin
- **JSON**: Jackson 2.19
- **日志框架**: SLF4J 2.0 + Logback 1.4
- **Native 交互**: JNA 5.17（Windows WinDivert / Unix libc）
- **其他**: Guava, Apache Commons

## License

MIT License
