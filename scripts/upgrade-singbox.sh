#!/usr/bin/env bash
# 只改版本针。不下载 AAR，也不声称已经跑过核心兼容测试。
set -euo pipefail

version="${1:-}"
if [[ ! "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo "用法: scripts/upgrade-singbox.sh 1.14.9"
  exit 1
fi

pin="core-api/src/main/kotlin/io/github/thethreedays/singboxclient/core/SingBoxPin.kt"
python3 - "$pin" "$version" <<'PY'
import pathlib, re, sys
path, version = sys.argv[1:]
file = pathlib.Path(path)
text = file.read_text()
text = re.sub(r'const val VERSION = "[^"]*"', f'const val VERSION = "{version}"', text, count=1)
text = re.sub(r'const val TAG = "[^"]*"', f'const val TAG = "v{version}"', text, count=1)
file.write_text(text)
PY

echo "SingBoxPin 已改为 ${version}。"
echo "接下来请自己运行 scripts/build-libbox.sh，再跑 ./gradlew test。"
echo "这个脚本没有下载 AAR，也没有替你做核心兼容测试。"
