@echo off
REM 以管理员身份启动 JPC.exe（WinDivert 需要管理员权限）。
REM 正常情况下打包时已给 JPC.exe 嵌入 requireAdministrator 清单，双击即可提权；
REM 本脚本是清单未嵌入时的兜底。
setlocal
set APP_DIR=%~dp0
powershell -NoProfile -Command "Start-Process -FilePath '%APP_DIR%JPC.exe' -Verb RunAs"
endlocal
