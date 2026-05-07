@echo off
setlocal enabledelayedexpansion

title JPC Proxy Client

REM 获取脚本所在目录
set SCRIPT_DIR=%~dp0
set BASE_DIR=%SCRIPT_DIR%..

REM Java 命令
set JAVA_EXE=java

REM 检查 JAVA_HOME
if "%JAVA_HOME%"=="" (
    echo 错误：未设置 JAVA_HOME 环境变量
    pause
    exit /b 1
)

set JAVA_CMD=%JAVA_HOME%\bin\%JAVA_EXE%

REM 检查 Java 是否存在
if not exist "%JAVA_CMD%" (
    echo 错误：Java 不存在：%JAVA_CMD%
    pause
    exit /b 1
)

REM 构建 classpath
set CLASSPATH=
for %%i in ("%BASE_DIR%\lib\*.jar") do (
    set CLASSPATH=!CLASSPATH!;%%i
)

REM JVM 参数
set JVM_OPTS=-Xms512m -Xmx2048m
set JVM_OPTS=%JVM_OPTS% -XX:+UseG1GC
set JVM_OPTS=%JVM_OPTS% -Dfile.encoding=UTF-8
set JVM_OPTS=%JVM_OPTS% -Dlogback.configurationFile=%BASE_DIR%\conf\logback.xml

REM 应用参数
set APP_OPTS=-Dconfig.dir=%BASE_DIR%\conf -Dlog.dir=%BASE_DIR%\log

REM 主类
set MAIN_CLASS=com.tony.jpc.server.JpcServerApplication

REM 处理命令行参数
if "%1"=="" goto main
if "%1"=="start" goto start
if "%1"=="stop" goto stop
if "%1"=="restart" goto restart
if "%1"=="install-service" goto install_service
if "%1"=="uninstall-service" goto uninstall_service

:usage
echo 用法：jpc [command]
echo 命令:
echo   start           启动应用
echo   stop            停止应用
echo   restart         重启应用
echo   install-service 安装为系统服务
echo   uninstall-service 卸载系统服务
goto end

:start
echo 正在启动 JPC Proxy Client...
%JAVA_CMD% %JVM_OPTS% %APP_OPTS% -cp "%BASE_DIR%\lib\*;%CLASSPATH%" %MAIN_CLASS%
goto end

:stop
echo 正在停止 JPC Proxy Client...
wmic process where "CommandLine like '%%JpcServerApplication%%'" delete
echo 已发送停止信号
goto end

:restart
call :stop
timeout /t 3 /nobreak >nul
call :start
goto end

:install_service
echo 正在安装系统服务...
set SERVICE_NAME=JPCProxy
set SERVICE_DISPLAY=JPC Proxy Client
set SERVICE_DESC=高性能代理客户端 - 支持多操作系统网络拦截和代理转发

sc create %SERVICE_NAME% binPath= "\"%JAVA_CMD%\" %JVM_OPTS% %APP_OPTS% -cp \"%BASE_DIR%\lib\*;%CLASSPATH%\" %MAIN_CLASS%" start= auto
sc config %SERVICE_NAME% DisplayName= "%SERVICE_DISPLAY%"
sc description %SERVICE_NAME% "%SERVICE_DESC%"

echo 系统服务已安装：%SERVICE_NAME%
echo 使用以下命令管理服务:
echo   net start %SERVICE_NAME%    - 启动服务
echo   net stop %SERVICE_NAME%     - 停止服务
echo   sc delete %SERVICE_NAME%    - 删除服务
goto end

:uninstall_service
echo 正在卸载系统服务...
sc stop JPCProxy
sc delete JPCProxy
echo 系统服务已卸载
goto end

:main
%JAVA_CMD% %JVM_OPTS% %APP_OPTS% -cp "%BASE_DIR%\lib\*;%CLASSPATH%" %MAIN_CLASS%

:end
endlocal
