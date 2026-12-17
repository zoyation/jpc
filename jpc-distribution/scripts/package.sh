#!/usr/bin/env bash
# JPC Linux/macOS 打包脚本：jlink 裁剪运行时 + jpackage 生成自带 JRE 的应用目录
#
# 用法：
#   jpc-distribution/scripts/package.sh            # 生成免安装目录 + 压缩包
#   jpc-distribution/scripts/package.sh --dmg      # macOS 额外生成 .dmg
#   jpc-distribution/scripts/package.sh --deb      # Linux 额外生成 .deb（需要 dpkg/fakeroot）
#
# 前置条件：JDK 17+（JAVA_HOME 或 PATH 中有 jlink/jpackage）、Maven
# 产物在 jpc-distribution/target/dist 下

set -euo pipefail

APP_NAME="JPC"
APP_VERSION="1.0.0"
MAIN_CLASS="com.tony.jpc.server.JpcServerApplication"

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
DIST_DIR="$(dirname "$SCRIPT_DIR")"
PROJECT_DIR="$(dirname "$DIST_DIR")"
INPUT_DIR="$DIST_DIR/target/jpackage-input"
RUNTIME_DIR="$DIST_DIR/target/runtime"
DEST_DIR="$DIST_DIR/target/dist"

JAVA_HOME="${JAVA_HOME:-}"
if [ -n "$JAVA_HOME" ]; then
    JAVA="$JAVA_HOME/bin/java"
    JLINK="$JAVA_HOME/bin/jlink"
    JPACKAGE="$JAVA_HOME/bin/jpackage"
else
    JAVA="$(command -v java)"
    JLINK="$(command -v jlink)"
    JPACKAGE="$(command -v jpackage)"
fi
for tool in "$JAVA" "$JLINK" "$JPACKAGE"; do
    [ -x "$tool" ] || { echo "找不到工具：$tool" >&2; exit 1; }
}

EXTRA_TYPE=""
case "${1:-}" in
    --dmg) EXTRA_TYPE="dmg" ;;
    --deb) EXTRA_TYPE="deb" ;;
    "") ;;
    *) echo "用法: $0 [--dmg|--deb]" >&2; exit 1 ;;
esac

# ---- 1. Maven 构建并收集运行期 jar ----
echo "==> Maven 构建..."
( cd "$PROJECT_DIR" && mvn -q -pl jpc-distribution -am package -DskipTests -Dskip.frontend=true )

MAIN_JAR="$(ls "$INPUT_DIR"/jpc-server-*.jar 2>/dev/null | head -1 || true)"
[ -n "$MAIN_JAR" ] || { echo "未在 $INPUT_DIR 找到 jpc-server-*.jar" >&2; exit 1; }

# ---- 2. jlink 裁剪运行时 ----
MODULES="java.base,java.desktop,java.instrument,java.logging,java.management,java.naming,java.security.jgss,java.sql,java.xml,jdk.crypto.ec,jdk.unsupported"

JAVA_MAJOR="$("$JAVA" -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -1)"
if [ "$JAVA_MAJOR" -ge 21 ] 2>/dev/null; then
    COMPRESS_ARG="--compress=zip-6"
else
    COMPRESS_ARG="--compress=2"
fi

echo "==> jlink 生成精简运行时..."
rm -rf "$RUNTIME_DIR"
"$JLINK" --add-modules "$MODULES" --output "$RUNTIME_DIR" \
    --strip-debug --no-header-files --no-man-pages "$COMPRESS_ARG"

# ---- 3. jpackage 生成自带运行时的应用目录 ----
echo "==> jpackage 生成免安装目录..."
rm -rf "$DEST_DIR"
mkdir -p "$DEST_DIR"

JAVA_OPTIONS="-Xms512m -Xmx2048m -XX:+UseG1GC -Dfile.encoding=UTF-8"

"$JPACKAGE" \
    --type app-image \
    --name "$APP_NAME" \
    --app-version "$APP_VERSION" \
    --description "JPC - Java Proxy Client" \
    --vendor "zoyation" \
    --input "$INPUT_DIR" \
    --main-jar "$(basename "$MAIN_JAR")" \
    --main-class "$MAIN_CLASS" \
    --runtime-image "$RUNTIME_DIR" \
    --dest "$DEST_DIR" \
    --java-options "$JAVA_OPTIONS"

if [ "$(uname)" = "Darwin" ]; then
    APP_DIR="$DEST_DIR/$APP_NAME.app"
else
    APP_DIR="$DEST_DIR/$APP_NAME"
fi
[ -e "$APP_DIR" ] || { echo "jpackage 未生成应用目录：$APP_DIR" >&2; exit 1; }

# ---- 4. 补齐 conf / log ----
echo "==> 补充配置目录..."
if [ "$(uname)" = "Darwin" ]; then
    CONF_TARGET="$APP_DIR/Contents/conf"
else
    CONF_TARGET="$APP_DIR/conf"
fi
mkdir -p "$CONF_TARGET" "$(dirname "$CONF_TARGET")/log"
cp -f "$DIST_DIR"/src/main/resources/* "$CONF_TARGET/"

# ---- 4b. 生成自带 JRE 的便携分发包（bin/conf/lib/jre/docs）----
# 注意：jlink 产物与操作系统绑定，只能在当前平台生成该平台的 JRE。
echo "==> 生成自带 JRE 的便携包..."
PORTABLE_PARENT="$DEST_DIR/portable"
PORTABLE_NAME="jpc-$APP_VERSION"
PORTABLE_DIR="$PORTABLE_PARENT/$PORTABLE_NAME"
rm -rf "$PORTABLE_PARENT"
mkdir -p "$PORTABLE_DIR"/{bin,conf,lib,docs,jre,log}
cp -f "$DIST_DIR"/src/main/scripts/*.sh "$PORTABLE_DIR/bin/"
cp -f "$DIST_DIR"/src/main/resources/* "$PORTABLE_DIR/conf/"
cp -f "$PROJECT_DIR/README.md" "$PORTABLE_DIR/docs/"
cp -f "$INPUT_DIR"/*.jar "$PORTABLE_DIR/lib/"
cp -rf "$RUNTIME_DIR"/. "$PORTABLE_DIR/jre/"
OS_NAME="$(uname | tr '[:upper:]' '[:lower:]')"
PORTABLE_ZIP="$DEST_DIR/$APP_NAME-$APP_VERSION-$OS_NAME-with-jre.zip"
if command -v zip >/dev/null 2>&1; then
    ( cd "$PORTABLE_PARENT" && zip -qr "$PORTABLE_ZIP" "$PORTABLE_NAME" )
    echo "  便携包：$PORTABLE_ZIP"
else
    echo "  未找到 zip 命令，跳过便携压缩包；目录已生成：$PORTABLE_DIR" >&2
fi

# ---- 5. 打包压缩 ----
echo "==> 压缩..."
TARBALL="$DEST_DIR/$APP_NAME-$APP_VERSION-$(uname | tr '[:upper:]' '[:lower:]').tar.gz"
( cd "$DEST_DIR" && tar -czf "$TARBALL" "$(basename "$APP_DIR")" )

# ---- 6. 可选的系统包 ----
if [ "$EXTRA_TYPE" = "dmg" ] || [ "$EXTRA_TYPE" = "deb" ]; then
    echo "==> jpackage 生成 $EXTRA_TYPE..."
    "$JPACKAGE" \
        --type "$EXTRA_TYPE" \
        --name "$APP_NAME" \
        --app-version "$APP_VERSION" \
        --description "JPC - Java Proxy Client" \
        --vendor "zoyation" \
        --input "$INPUT_DIR" \
        --main-jar "$(basename "$MAIN_JAR")" \
        --main-class "$MAIN_CLASS" \
        --runtime-image "$RUNTIME_DIR" \
        --dest "$DEST_DIR" \
        --java-options "$JAVA_OPTIONS" \
        || echo "生成 $EXTRA_TYPE 失败（可能缺少系统打包工具），免安装目录不受影响" >&2
fi

echo ""
echo "打包完成：$APP_DIR"
echo "  压缩包：$TARBALL"
echo "  便携包（自带 JRE，免安装 Java）：$PORTABLE_ZIP"
