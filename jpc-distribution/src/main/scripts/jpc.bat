@echo off
setlocal enabledelayedexpansion

REM Switch console to UTF-8 so Java logs (UTF-8) display correctly
chcp 65001 >nul

title JPC Proxy Client

REM Script directory and base directory
set SCRIPT_DIR=%~dp0
set BASE_DIR=%SCRIPT_DIR%..

REM Java command: prefer the bundled JRE to avoid requiring a separate Java install
set JAVA_EXE=java.exe
set JAVA_CMD=%BASE_DIR%\jre\bin\%JAVA_EXE%

if not exist "%JAVA_CMD%" (
    if "%JAVA_HOME%"=="" (
        echo Error: bundled JRE not found and JAVA_HOME is not set
        pause
        exit /b 1
    )
    set JAVA_CMD=%JAVA_HOME%\bin\%JAVA_EXE%
)

if not exist "%JAVA_CMD%" (
    echo Error: Java not found: %JAVA_CMD%
    pause
    exit /b 1
)

REM Use classpath wildcard lib\* so Java expands all jars in the directory,
REM avoiding the Windows 8191-char command line limit.
set CLASSPATH=%BASE_DIR%\lib\*

REM JVM options
set JVM_OPTS=-Xms512m -Xmx2048m
set JVM_OPTS=%JVM_OPTS% -XX:+UseG1GC
set JVM_OPTS=%JVM_OPTS% -Dfile.encoding=UTF-8
set JVM_OPTS=%JVM_OPTS% -Dlogback.configurationFile=%BASE_DIR%\conf\logback.xml

REM Application options
set APP_OPTS=-Dconfig.dir=%BASE_DIR%\conf -Dlog.dir=%BASE_DIR%\log

REM Main class
set MAIN_CLASS=com.tony.jpc.server.JpcServerApplication

if "%1"=="" goto main
if "%1"=="start" goto start
if "%1"=="stop" goto stop
if "%1"=="restart" goto restart
if "%1"=="install-service" goto install_service
if "%1"=="uninstall-service" goto uninstall_service

:usage
echo Usage: jpc [command]
echo Commands:
echo   start            Start the application
echo   stop             Stop the application
echo   restart          Restart the application
echo   install-service  Install as a Windows service
echo   uninstall-service  Uninstall the Windows service
goto end

:start
echo Starting JPC Proxy Client...
%JAVA_CMD% %JVM_OPTS% %APP_OPTS% -cp "%CLASSPATH%" %MAIN_CLASS%
goto end

:stop
echo Stopping JPC Proxy Client...
wmic process where "CommandLine like '%%JpcServerApplication%%'" delete
echo Stop signal sent
goto end

:restart
call :stop
timeout /t 3 /nobreak >nul
call :start
goto end

:install_service
echo Installing Windows service...
set SERVICE_NAME=JPCProxy
set SERVICE_DISPLAY=JPC Proxy Client
set SERVICE_DESC=High-performance proxy client

sc create %SERVICE_NAME% binPath= "\"%JAVA_CMD%\" %JVM_OPTS% %APP_OPTS% -cp \"%CLASSPATH%\" %MAIN_CLASS%" start= auto
sc config %SERVICE_NAME% DisplayName= "%SERVICE_DISPLAY%"
sc description %SERVICE_NAME% "%SERVICE_DESC%"

echo Service installed: %SERVICE_NAME%
echo Manage with:
echo   net start %SERVICE_NAME%    - start
echo   net stop %SERVICE_NAME%     - stop
echo   sc delete %SERVICE_NAME%    - delete
goto end

:uninstall_service
echo Uninstalling Windows service...
sc stop JPCProxy
sc delete JPCProxy
echo Service uninstalled
goto end

:main
%JAVA_CMD% %JVM_OPTS% %APP_OPTS% -cp "%CLASSPATH%" %MAIN_CLASS%

:end
endlocal
