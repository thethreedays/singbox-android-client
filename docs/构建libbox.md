# 构建 libbox

航道的数据面是 sing-box，通过官方 `libbox`（gomobile）进 Android。当前钉死的稳定版是 **1.14.9**（标签 `v1.14.9`，2026-12-11）。

GitHub Release 里没有单独的、可核验来源的 `libbox.aar`，只有官方客户端 APK 和各平台的 sing-box 可执行文件。所以仓库不内置这份二进制。没有 AAR 时 Gradle 使用 `:core-stub`：工程能编译，点连接会说明核心还没链入，并且**不会**建立一条把流量吸进去再丢掉的 TUN。

## 自己构建

脚本：`scripts/build-libbox.sh`。它只克隆 `https://github.com/SagerNet/sing-box` 的标签 `v1.14.9`，再跑上游自己的 `cmd/internal/build_libbox -target android -platform android/arm64`。产物只含 `arm64-v8a`。上游非调试构建已经去掉符号表和调试信息。

需要：

- OpenJDK 17。上游脚本会拒绝其他主版本。应用本身用 JDK 21 编译，这两件事不冲突，构建 AAR 时把 `JAVA_HOME` 指到 17 即可。
- Go 1.26.0（`go.mod` 里的版本）。
- Android SDK，以及 NDK **28.0.13004108**。上游优先用这个版本，换别的会打出不可复现的警告。
- `ANDROID_HOME` 已设置，并且 SDK 许可证已经接受。

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
./scripts/build-libbox.sh
./gradlew assembleDebug
```

产物是 `core-libbox/libs/libbox.aar`。该路径已在 `.gitignore` 里。文件出现后，`settings.gradle.kts` 会改把 `:core-libbox` 编进来。

如果适配代码对不上 gomobile 生成的名字（常见的是某个 `*Ref` 类型不存在），按编译错误把后缀去掉或加上。接口以标签 `v1.14.9` 的 `experimental/libbox` 为准，不跟上游 `dev` 分支漂移。

## 不要做的事

- 不要从论坛、网盘或来路不明的 Maven 仓库下载 `libbox.aar`。
- 不要把 AAR 提交进 git。
- 不要为了“先能连上”去改 `core-stub`，让它建立一条没有人读的 TUN。
