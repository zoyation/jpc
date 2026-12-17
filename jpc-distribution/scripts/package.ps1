# JPC Windows 打包脚本：jlink 裁剪运行时 + jpackage 生成自带 JRE 的 exe
#
# 用法（在仓库任意位置执行，脚本会自行定位项目根目录）：
#   powershell -ExecutionPolicy Bypass -File jpc-distribution\scripts\package.ps1
#   powershell -ExecutionPolicy Bypass -File jpc-distribution\scripts\package.ps1 -Installer   # 额外生成安装包（需要 WiX）
#
# 前置条件：
#   - JDK 17+（JAVA_HOME 指向它，或传 -JavaHome），带 jlink/jpackage
#   - Maven（mvn 在 PATH 中）
#   - 生成安装包需要 WiX Toolset 3.x 在 PATH 中（没有也能产出免安装目录）
#
# 产物（jpc-distribution\target\dist 下）：
#   JPC\            免安装目录：JPC.exe + 内置运行时 + conf + log，双击 JPC.exe 即用
#   JPC-1.0.0-win.zip  上述目录的压缩包
#   JPC-1.0.0.exe      安装包（仅 -Installer，需 WiX）

param(
    [string]$JavaHome = $env:JAVA_HOME,
    [switch]$Installer
)

$ErrorActionPreference = 'Stop'

$AppName    = 'JPC'
$AppVersion = '1.0.0'
$MainClass  = 'com.tony.jpc.server.JpcServerApplication'

# 脚本目录(scripts) -> jpc-distribution -> 仓库根(jpc)
$DistDir    = Split-Path -Parent $PSScriptRoot
$ProjectDir = Split-Path -Parent $DistDir
$InputDir  = Join-Path $DistDir 'target\jpackage-input'
$RuntimeDir = Join-Path $DistDir 'target\runtime'
$DestDir   = Join-Path $DistDir 'target\dist'

if (-not $JavaHome) {
    throw '未设置 JAVA_HOME，请设置 JDK 17+ 或用 -JavaHome 指定'
}
$Java = Join-Path $JavaHome 'bin\java.exe'
$Jlink = Join-Path $JavaHome 'bin\jlink.exe'
$Jpackage = Join-Path $JavaHome 'bin\jpackage.exe'
foreach ($tool in @($Java, $Jlink, $Jpackage)) {
    if (-not (Test-Path $tool)) { throw "找不到工具：$tool" }
}

# ---- 1. Maven 构建并收集运行期 jar ----
Write-Host '==> Maven 构建...'
Push-Location $ProjectDir
try {
    # 用引号包裹含点号的参数，避免 Windows PowerShell 5.1 将 -Dskip.frontend=true 拆成两个参数
    mvn -q "-pl" "jpc-distribution" "-am" "package" "-DskipTests" "-Dskip.frontend=true"
    if ($LASTEXITCODE -ne 0) { throw "Maven 构建失败（exit=$LASTEXITCODE）" }
} finally {
    Pop-Location
}

$MainJar = Get-ChildItem -Path $InputDir -Filter 'jpc-server-*.jar' | Select-Object -First 1
if (-not $MainJar) { throw "未在 $InputDir 找到 jpc-server-*.jar" }

# ---- 2. jlink 裁剪运行时 ----
# 应用是 classpath 应用，按第三方库的实际需要列模块：
#   jdk.unsupported - Netty/JNA 用的 sun.misc.Unsafe
#   java.naming     - Netty DNS 解析
#   java.management - 日志/JMX
#   其余为常用基础模块
$Modules = 'java.base,java.desktop,java.instrument,java.logging,java.management,java.naming,java.security.jgss,java.sql,java.xml,jdk.crypto.ec,jdk.unsupported'

# jlink 的 --compress 取值随 JDK 版本变化（21+ 用 zip-N）
$JavaMajor = 0
try {
    $verLine = (& $Java -version 2>&1 | Select-String -Pattern 'version' | Select-Object -First 1).ToString()
    if ($verLine -match '"(\d+)(\.(\d+))?') {
        $JavaMajor = if ($Matches[3]) { [int]$Matches[2] } else { [int]$Matches[1] }
    }
} catch { $JavaMajor = 17 }
$CompressArgs = @()
if ($JavaMajor -ge 21) { $CompressArgs = @('--compress=zip-6') } else { $CompressArgs = @('--compress=2') }

Write-Host '==> jlink 生成精简运行时...'
if (Test-Path $RuntimeDir) { Remove-Item -Recurse -Force $RuntimeDir }
& $Jlink --add-modules $Modules --output $RuntimeDir --strip-debug --no-header-files --no-man-pages @CompressArgs
if ($LASTEXITCODE -ne 0) { throw "jlink 失败（exit=$LASTEXITCODE）" }

# ---- 3. jpackage 生成自带运行时的应用目录 ----
Write-Host '==> jpackage 生成免安装目录...'
if (Test-Path $DestDir) { Remove-Item -Recurse -Force $DestDir }
New-Item -ItemType Directory -Force -Path $DestDir | Out-Null

$JavaOptions = @(
    '-Xms512m',
    '-Xmx2048m',
    '-XX:+UseG1GC',
    '-Dfile.encoding=UTF-8'
)

& $Jpackage `
    --type app-image `
    --name $AppName `
    --app-version $AppVersion `
    --description 'JPC - Java Proxy Client' `
    --vendor 'zoyation' `
    --input $InputDir `
    --main-jar $MainJar.Name `
    --main-class $MainClass `
    --runtime-image $RuntimeDir `
    --dest $DestDir `
    --win-console `
    --java-options ($JavaOptions -join ' ')
if ($LASTEXITCODE -ne 0) { throw "jpackage 失败（exit=$LASTEXITCODE）" }

$AppDir = Join-Path $DestDir $AppName
$Exe = Join-Path $AppDir "$AppName.exe"
if (-not (Test-Path $Exe)) { throw "未生成启动器：$Exe" }

# ---- 4. 补齐 conf / log / 兜底提权脚本 ----
Write-Host '==> 补充配置目录...'
$ConfDir = Join-Path $AppDir 'conf'
New-Item -ItemType Directory -Force -Path $ConfDir | Out-Null
Copy-Item -Recurse -Force (Join-Path $DistDir 'src\main\resources\*') $ConfDir
New-Item -ItemType Directory -Force -Path (Join-Path $AppDir 'log') | Out-Null
Copy-Item -Force (Join-Path $DistDir 'src\main\scripts\jpc-admin.bat') $AppDir

# ---- 4b. 生成自带 JRE 的便携分发包（bin/conf/lib/jre/docs）----
# jlink 产物与操作系统绑定，此处生成的是 Windows 运行时。
Write-Host '==> 生成自带 JRE 的便携包...'
$PortableParent = Join-Path $DestDir 'portable'
$PortableName = "jpc-$AppVersion"
$PortableDir = Join-Path $PortableParent $PortableName
if (Test-Path $PortableParent) { Remove-Item -Recurse -Force $PortableParent }
foreach ($sub in @('bin', 'conf', 'lib', 'docs', 'jre', 'log')) {
    New-Item -ItemType Directory -Force -Path (Join-Path $PortableDir $sub) | Out-Null
}
Copy-Item -Force (Join-Path $DistDir 'src\main\scripts\jpc.bat') (Join-Path $PortableDir 'bin')
Copy-Item -Force (Join-Path $DistDir 'src\main\resources\*') (Join-Path $PortableDir 'conf')
Copy-Item -Force (Join-Path $ProjectDir 'README.md') (Join-Path $PortableDir 'docs')
Copy-Item -Force (Join-Path $InputDir '*.jar') (Join-Path $PortableDir 'lib')
Copy-Item -Recurse -Force (Join-Path $RuntimeDir '*') (Join-Path $PortableDir 'jre')
$PortableZip = Join-Path $DestDir "$AppName-$AppVersion-win-with-jre.zip"
if (Test-Path $PortableZip) { Remove-Item -Force $PortableZip }
Compress-Archive -Path $PortableDir -DestinationPath $PortableZip

# ---- 5. 给 exe 嵌入 requireAdministrator 清单（WinDivert 需要管理员权限）----
# mt.exe 随 Windows SDK / Visual Studio 一起安装，找不到就跳过，此时用 jpc-admin.bat 启动
$Mt = Get-ChildItem -Path 'C:\Program Files (x86)\Windows Kits\10\bin' -Recurse -Filter 'mt.exe' -ErrorAction SilentlyContinue |
      Where-Object { $_.FullName -match '\\x64\\' } |
      Select-Object -First 1
if ($Mt) {
    Write-Host '==> 嵌入 requireAdministrator 清单...'
    $Manifest = Join-Path $DistDir 'src\main\scripts\requireAdministrator.manifest'
    & $Mt.FullName -nologo -manifest $Manifest -outputresource:"$Exe"
    if ($LASTEXITCODE -ne 0) { Write-Warning '嵌入清单失败，可使用目录中的 jpc-admin.bat 提权启动' }
} else {
    Write-Warning '未找到 mt.exe（Windows SDK），跳过清单嵌入；请用 jpc-admin.bat 以管理员身份启动'
}

# ---- 6. 打 zip ----
Write-Host '==> 压缩为 zip...'
$ZipPath = Join-Path $DestDir "$AppName-$AppVersion-win.zip"
if (Test-Path $ZipPath) { Remove-Item -Force $ZipPath }
Compress-Archive -Path $AppDir -DestinationPath $ZipPath

# ---- 7. 可选：生成安装包（需要 WiX 3.x）----
if ($Installer) {
    Write-Host '==> jpackage 生成安装包（需要 WiX）...'
    & $Jpackage `
        --type exe `
        --name $AppName `
        --app-version $AppVersion `
        --description 'JPC - Java Proxy Client' `
        --vendor 'zoyation' `
        --input $InputDir `
        --main-jar $MainJar.Name `
        --main-class $MainClass `
        --runtime-image $RuntimeDir `
        --dest $DestDir `
        --win-console `
        --win-dir-chooser `
        --win-menu `
        --win-shortcut `
        --win-menu-group 'JPC' `
        --java-options ($JavaOptions -join ' ')
    if ($LASTEXITCODE -ne 0) {
        Write-Warning '生成安装包失败：请确认已安装 WiX Toolset 3.x 并加入 PATH；免安装目录不受影响'
    }
}

Write-Host ''
Write-Host "打包完成：$AppDir"
Write-Host "  启动器：$Exe（双击运行；若无管理员权限请用同目录 jpc-admin.bat）"
Write-Host "  压缩包：$ZipPath"
Write-Host "  便携包（自带 JRE，免安装 Java）：$PortableZip"
if ($Installer) { Write-Host "  安装包：$(Join-Path $DestDir "$AppName-$AppVersion.exe")" }
