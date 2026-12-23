#!/usr/bin/env bash
# 在 Linux 上打 Windows x64 便携包：胖 JAR + Windows JRE + 启动器。
# Compose 的 exe/msi 安装包必须在 Windows 上生成，这里不假装已经打出来。
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="${ROOT}/desktop/build/windows-portable"
STAGE="${OUT}/Hangxian"
VERSION="0.1.0"
JRE_URL="https://api.adoptium.net/v3/binary/latest/21/ga/windows/x64/jre/hotspot/normal/eclipse"

cd "$ROOT"
./gradlew :desktop:jar --offline >/dev/null 2>&1 || ./gradlew :desktop:jar

rm -rf "$STAGE"
mkdir -p "$STAGE/app" "$STAGE/runtime" "$STAGE/core" "$OUT"

JAR="$(find desktop/build/libs -name 'desktop*.jar' | head -n 1)"
if [[ -z "$JAR" ]]; then
  echo "没有找到 desktop jar" >&2
  exit 1
fi

# 运行还需要依赖。用 Gradle 把运行时 classpath 拷出来。
./gradlew :desktop:copyRuntimeLibs
cp "$JAR" "$STAGE/app/hangxian.jar"
cp desktop/build/runtime-libs/*.jar "$STAGE/app/"
# 构建机是 Linux，运行时库里是 Linux 的 Skiko。Windows 包必须换成 windows-x64。
rm -f "$STAGE/app"/skiko-awt-runtime-linux-*.jar
SKIKO_VER="0.8.18"
curl -fsSL "https://repo1.maven.org/maven2/org/jetbrains/skiko/skiko-awt-runtime-windows-x64/${SKIKO_VER}/skiko-awt-runtime-windows-x64-${SKIKO_VER}.jar" \
  -o "$STAGE/app/skiko-awt-runtime-windows-x64-${SKIKO_VER}.jar"

if [[ ! -x "$STAGE/runtime/bin/java.exe" && ! -f "$STAGE/runtime/bin/java.exe" ]]; then
  echo "下载 Windows JRE 21"
  curl -fsSL "$JRE_URL" -o "$OUT/jre.zip"
  rm -rf "$OUT/jre"
  unzip -qo "$OUT/jre.zip" -d "$OUT/jre"
  JRE_HOME="$(find "$OUT/jre" -type f -name 'java.exe' | head -n 1 | xargs -r dirname | xargs -r dirname)"
  if [[ -z "$JRE_HOME" || ! -f "$JRE_HOME/bin/java.exe" ]]; then
    echo "Windows JRE 解压后没有 bin/java.exe" >&2
    exit 1
  fi
  rm -rf "$STAGE/runtime"
  mkdir -p "$STAGE/runtime"
  cp -a "$JRE_HOME"/. "$STAGE/runtime/"
fi

if [[ -f desktop/core/sing-box.exe ]]; then
  cp desktop/core/sing-box.exe "$STAGE/core/"
  [[ -f desktop/core/libcronet.dll ]] && cp desktop/core/libcronet.dll "$STAGE/core/"
  [[ -f desktop/core/wintun.dll ]] && cp desktop/core/wintun.dll "$STAGE/core/"
else
  echo "未找到 desktop/core/sing-box.exe。zip 仍可打开界面，连接前请按文档放入官方核心。"
fi

GOOS=windows GOARCH=amd64 CGO_ENABLED=0 go build -o "$STAGE/Hangxian.exe" "$ROOT/scripts/windows-launcher.go"

cat > "$STAGE/使用说明.txt" <<'EOF'
航道 Windows 便携版

1. 解压整个文件夹。
2. TUN 全隧道需要右键 Hangxian.exe，选择“以管理员身份运行”。
3. 如果 core 目录里没有 sing-box.exe，先按 docs/Windows桌面版.md 放入官方 1.14.9 核心。
4. 默认全隧道、加密 DNS、加密存储。系统代理不是默认。
EOF

cp docs/Windows桌面版.md "$STAGE/"
(
  cd "$OUT"
  rm -f "Hangxian-Windows-x64-${VERSION}.zip" "Hangxian-Windows-x64-app-${VERSION}.zip" "Hangxian-Windows-x64-core-1.14.9.zip"
  zip -qr "Hangxian-Windows-x64-${VERSION}.zip" Hangxian
  # 完整包大约 125MiB。交付目录单文件上限更小，所以再拆成应用包和官方核心包。
  zip -qr "Hangxian-Windows-x64-app-${VERSION}.zip" Hangxian -x "Hangxian/core/*"
  if [[ -f Hangxian/core/sing-box.exe ]]; then
    zip -qr "Hangxian-Windows-x64-core-1.14.9.zip" Hangxian/core
  fi
)
echo "$OUT/Hangxian-Windows-x64-${VERSION}.zip"
