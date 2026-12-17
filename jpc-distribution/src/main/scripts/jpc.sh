#!/bin/bash

# JPC Proxy Client 启动脚本

# 获取脚本所在目录
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
BASE_DIR="$(dirname "$SCRIPT_DIR")"

# Java 命令：优先使用分发包自带的 JRE，避免用户额外安装 Java
JAVA_EXE="java"
if [ -x "$BASE_DIR/jre/bin/$JAVA_EXE" ]; then
    JAVA_CMD="$BASE_DIR/jre/bin/$JAVA_EXE"
elif [ -n "$JAVA_HOME" ] && [ -x "$JAVA_HOME/bin/$JAVA_EXE" ]; then
    JAVA_CMD="$JAVA_HOME/bin/$JAVA_EXE"
elif command -v "$JAVA_EXE" >/dev/null 2>&1; then
    JAVA_CMD="$(command -v "$JAVA_EXE")"
else
    echo "错误：未找到 Java（分发包 jre/ 缺失，JAVA_HOME 未设置，PATH 中也无 java）"
    exit 1
fi

# JVM 参数
JVM_OPTS="-Xms512m -Xmx2048m"
JVM_OPTS="$JVM_OPTS -XX:+UseG1GC"
JVM_OPTS="$JVM_OPTS -Dfile.encoding=UTF-8"
JVM_OPTS="$JVM_OPTS -Dlogback.configurationFile=$BASE_DIR/conf/logback.xml"
# 透明代理需反射获取 Netty Channel 的文件描述符（SO_ORIGINAL_DST / getsockname）
JVM_OPTS="$JVM_OPTS --add-opens java.base/sun.nio.ch=ALL-UNNAMED --add-opens java.base/java.io=ALL-UNNAMED"

# 应用参数
APP_OPTS="-Dconfig.dir=$BASE_DIR/conf -Dlog.dir=$BASE_DIR/log"

# 主类
MAIN_CLASS="com.tony.jpc.server.JpcServerApplication"

# PID 文件
PID_FILE="$BASE_DIR/jpc.pid"

# 日志文件
LOG_FILE="$BASE_DIR/log/jpc.out"

case "$1" in
    start)
        echo "正在启动 JPC Proxy Client..."
        
        # 确保日志目录存在
        mkdir -p "$BASE_DIR/log"
        
        # 后台启动
        nohup $JAVA_CMD $JVM_OPTS $APP_OPTS -cp "$BASE_DIR/lib/*:$BASE_DIR/conf" $MAIN_CLASS > "$LOG_FILE" 2>&1 &
        echo $! > "$PID_FILE"
        
        echo "JPC Proxy Client 已启动 (PID: $!)"
        ;;
    
    stop)
        echo "正在停止 JPC Proxy Client..."
        
        if [ -f "$PID_FILE" ]; then
            PID=$(cat "$PID_FILE")
            kill $PID
            rm -f "$PID_FILE"
            echo "已发送停止信号 (PID: $PID)"
        else
            # 尝试通过进程名查找
            PID=$(ps aux | grep "$MAIN_CLASS" | grep -v grep | awk '{print $2}')
            if [ -n "$PID" ]; then
                kill $PID
                echo "已发送停止信号 (PID: $PID)"
            else
                echo "未找到运行中的进程"
            fi
        fi
        ;;
    
    restart)
        $0 stop
        sleep 3
        $0 start
        ;;
    
    status)
        if [ -f "$PID_FILE" ]; then
            PID=$(cat "$PID_FILE")
            if ps -p $PID > /dev/null; then
                echo "JPC Proxy Client 运行中 (PID: $PID)"
                exit 0
            else
                echo "进程已停止，但 PID 文件仍存在"
                exit 1
            fi
        else
            echo "JPC Proxy Client 未运行"
            exit 1
        fi
        ;;
    
    install-service)
        echo "正在安装系统服务..."
        
        OS=$(uname -s)
        
        case "$OS" in
            Linux)
                # 创建 systemd 服务文件
                SERVICE_FILE="/etc/systemd/system/jpc.service"
                
                cat > "$SERVICE_FILE" << EOF
[Unit]
Description=JPC Proxy Client
After=network.target

[Service]
Type=forking
User=root
WorkingDirectory=$BASE_DIR
ExecStart=$JAVA_CMD $JVM_OPTS $APP_OPTS -cp "$BASE_DIR/lib/*:$BASE_DIR/conf" $MAIN_CLASS
ExecStop=/bin/kill -SIGTERM \$MAINPID
PIDFile=$PID_FILE
Restart=on-failure

[Install]
WantedBy=multi-user.target
EOF
                
                # 重新加载 systemd
                systemctl daemon-reload
                
                # 启用并启动服务
                systemctl enable jpc
                systemctl start jpc
                
                echo "系统服务已安装：jpc.service"
                echo "使用以下命令管理服务:"
                echo "  systemctl start jpc    - 启动服务"
                echo "  systemctl stop jpc     - 停止服务"
                echo "  systemctl status jpc   - 查看状态"
                echo "  systemctl disable jpc  - 禁用服务"
                ;;
            
            Darwin)
                # macOS 使用 launchd
                PLIST_FILE="/Library/LaunchDaemons/com.tony.jpc.plist"
                
                cat > "$PLIST_FILE" << EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>Label</key>
    <string>com.tony.jpc</string>
    <key>ProgramArguments</key>
    <array>
        <string>$JAVA_CMD</string>
        <string>$JVM_OPTS</string>
        <string>$APP_OPTS</string>
        <string>-cp</string>
        <string>$BASE_DIR/lib/*:$BASE_DIR/conf</string>
        <string>$MAIN_CLASS</string>
    </array>
    <key>RunAtLoad</key>
    <true/>
    <key>KeepAlive</key>
    <true/>
    <key>StandardOutPath</key>
    <string>$BASE_DIR/log/jpc.log</string>
    <key>StandardErrorPath</key>
    <string>$BASE_DIR/log/jpc.err</string>
</dict>
</plist>
EOF
                
                # 加载服务
                launchctl load "$PLIST_FILE"
                
                echo "系统服务已安装：com.tony.jpc"
                ;;
            
            *)
                echo "不支持的操作系统：$OS"
                exit 1
                ;;
        esac
        ;;
    
    uninstall-service)
        echo "正在卸载系统服务..."
        
        OS=$(uname -s)
        
        case "$OS" in
            Linux)
                systemctl stop jpc
                systemctl disable jpc
                rm -f /etc/systemd/system/jpc.service
                systemctl daemon-reload
                echo "系统服务已卸载"
                ;;
            
            Darwin)
                launchctl unload /Library/LaunchDaemons/com.tony.jpc.plist
                rm -f /Library/LaunchDaemons/com.tony.jpc.plist
                echo "系统服务已卸载"
                ;;
            
            *)
                echo "不支持的操作系统：$OS"
                exit 1
                ;;
        esac
        ;;
    
    *)
        echo "用法：$0 {start|stop|restart|status|install-service|uninstall-service}"
        exit 1
        ;;
esac

exit 0
