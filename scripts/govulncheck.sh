#!/usr/bin/env bash
# 检查官方 sing-box 标签里的已知 Go 漏洞。
# 应用自己没有 go.mod。标签需要 Go 1.26。工具链不够时退出 0，避免把 Android CI 拖红。
# 发现漏洞只打印，不在这里改上游。本脚本不下载 AAR。
set -euo pipefail

TAG="${1:-v1.14.9}"
need="go1.26"

if ! command -v go >/dev/null 2>&1; then
  echo "没有 go，跳过 govulncheck。"
  exit 0
fi

got="$(go env GOVERSION 2>/dev/null || true)"
case "$got" in
  go1.26*|go1.27*|go1.28*|go1.29*) ;;
  *)
    echo "当前是 ${got:-未知}，sing-box ${TAG} 需要 ${need}。跳过。"
    exit 0
    ;;
esac

workdir="$(mktemp -d)"
trap 'rm -rf "$workdir"' EXIT
git clone --depth 1 --branch "$TAG" https://github.com/SagerNet/sing-box.git "$workdir/sing-box"
cd "$workdir/sing-box"
go install golang.org/x/vuln/cmd/govulncheck@latest
echo "govulncheck ${TAG}"
govulncheck ./... || echo "govulncheck 有发现。上游标签不在本仓库里修改，请看上面的列表。"
exit 0
