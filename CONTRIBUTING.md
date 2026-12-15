# 参与

航道是 GPL-3.0。改动请保持安全默认：新开关默认关闭，除非它不降低现有的加密和全隧道行为。

## 本地检查

```bash
./gradlew test assembleDebug
./gradlew checkModuleBoundaries
./gradlew :core-api:jacocoTestReport :subscription:jacocoTestReport
```

`test` 会先跑模块边界检查。`:core-api` 和 `:subscription` 不能 import Android。覆盖率报告只生成 HTML 和 XML，没有失败门槛。

CI 的 Android 工作流跑 `test assembleDebug`。没有模拟器，所以不跑 Macrobenchmark、Compose 仪器测试或端到端测试。ktlint 和 detekt 没有接上，现有代码没有格式基线，接上会把这条流水线打红。

## 核心版本

`scripts/upgrade-singbox.sh 1.x.y` 只改 `SingBoxPin`。它不下载 AAR。改完后请自己用 `scripts/build-libbox.sh` 构建，再跑测试。`scripts/govulncheck.sh` 在 Go 1.26 可用时检查官方标签；工具链不够就跳过。

不要提交真实订阅地址、面板密码或 `libbox.aar`。
