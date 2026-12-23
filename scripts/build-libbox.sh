#!/usr/bin/env bash
# 从官方 sing-box 标签构建 libbox.aar。
# 产物放到 core-libbox/libs/libbox.aar 之后，再执行 ./gradlew assembleDebug，
# Gradle 会改用 :core-libbox，而不是 :core-stub。
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TAG="v1.14.9"
DEST="$ROOT/core-libbox/libs/libbox.aar"
SRC="$ROOT/.external/sing-box"

if [[ -z "${JAVA_HOME:-}" ]]; then
  echo "需要 JAVA_HOME 指向 OpenJDK 17。libbox 的构建脚本拒绝其他主版本。" >&2
  exit 1
fi
java_version="$(java -version 2>&1 || true)"
if ! grep -q 'openjdk version "17' <<<"$java_version"; then
  echo "当前 Java 不是 OpenJDK 17。sing-box $TAG 的 build_libbox 会因此失败。" >&2
  echo "$java_version" >&2
  exit 1
fi

if [[ -z "${ANDROID_HOME:-}" && -z "${ANDROID_SDK_ROOT:-}" ]]; then
  echo "需要 ANDROID_HOME，并且已安装 NDK 28.0.13004108。" >&2
  exit 1
fi

mkdir -p "$ROOT/.external" "$ROOT/core-libbox/libs"
if [[ ! -d "$SRC/.git" ]]; then
  git clone --depth 1 --branch "$TAG" https://github.com/SagerNet/sing-box.git "$SRC"
else
  git -C "$SRC" fetch --depth 1 origin "refs/tags/$TAG:refs/tags/$TAG"
  git -C "$SRC" checkout "$TAG"
fi

# go.mod 写的是 go 1.26.0。版本不对就不要继续，避免编出和标签不一致的库。
go_line="$(awk '/^go / { print; exit }' "$SRC/go.mod")"
echo "sing-box $TAG 需要 $go_line"
go version

(
  cd "$SRC"
  # 与 app/build.gradle.kts 的 splits.abi 保持一致；可通过 LIBBOX_PLATFORMS 覆盖。
  PLATFORMS="${LIBBOX_PLATFORMS:-android/arm64,android/arm,android/amd64}"
  go run ./cmd/internal/build_libbox -target android -platform "$PLATFORMS"
)

if [[ ! -f "$SRC/libbox.aar" ]]; then
  echo "没有生成 libbox.aar。请看上面的 Go 输出。" >&2
  exit 1
fi
cp "$SRC/libbox.aar" "$DEST"
echo "已写入 $DEST"
echo "接下来在仓库根目录执行 ./gradlew assembleDebug"
