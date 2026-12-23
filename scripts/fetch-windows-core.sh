#!/usr/bin/env bash
# 只取官方 sing-box 1.14.9 的 Windows amd64 包。不把二进制提交进 git。
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
VERSION="1.14.9"
TAG="v${VERSION}"
NAME="sing-box-${VERSION}-windows-amd64"
URL="https://github.com/SagerNet/sing-box/releases/download/${TAG}/${NAME}.zip"
DEST="${ROOT}/desktop/core"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

mkdir -p "$DEST"
echo "下载 ${URL}"
curl -fsSL "$URL" -o "$TMP/${NAME}.zip"
unzip -q "$TMP/${NAME}.zip" -d "$TMP"
BIN="$(find "$TMP" -name 'sing-box.exe' | head -n 1)"
CRONET="$(find "$TMP" -name 'libcronet.dll' | head -n 1 || true)"
WINTUN="$(find "$TMP" -name 'wintun.dll' | head -n 1 || true)"
if [[ -z "$BIN" ]]; then
  echo "压缩包里没有 sing-box.exe" >&2
  exit 1
fi
cp "$BIN" "$DEST/sing-box.exe"
# 官方 1.14.9 Windows 包带 libcronet.dll。WinTUN 由核心在需要时处理，压缩包里不一定有单独的 dll。
if [[ -n "${CRONET}" ]]; then
  cp "$CRONET" "$DEST/libcronet.dll"
fi
if [[ -n "${WINTUN}" ]]; then
  cp "$WINTUN" "$DEST/wintun.dll"
fi
echo "已放到 ${DEST}"
sha256sum "$DEST/sing-box.exe"
if [[ -f "$DEST/libcronet.dll" ]]; then
  sha256sum "$DEST/libcronet.dll"
fi
if [[ -f "$DEST/wintun.dll" ]]; then
  sha256sum "$DEST/wintun.dll"
fi
