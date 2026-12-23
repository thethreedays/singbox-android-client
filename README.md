# 航道

一个开源的 Android 机场客户端骨架。数据面使用 [sing-box](https://github.com/SagerNet/sing-box) **1.14.9** 的官方 `libbox`，界面是 Kotlin 和 Jetpack Compose。许可证是 GPL-3.0。

这是第一版骨架，不是可以代替现有客户端的完整产品。没有把 `libbox.aar` 放进仓库：Release 里没有单独、可核验的 AAR。构建方法在 [docs/构建libbox.md](docs/构建libbox.md)。代码从哪里读起，写在 [docs/架构说明.md](docs/架构说明.md)。

仓库里没有示例订阅，也不要把真实订阅地址或节点密钥提交进来。

## 安全默认

安全优先于速度。下面这些从第一天就是开着的，设置里没有关闭开关：

- 全隧道。IPv4 和 IPv6 的默认路由都进 TUN，不提供应用绕过。
- DNS 劫持，上游是 DoH，证书校验开着。
- 订阅和生成出的配置用 Android Keystore 加密，不参与备份。
- 只拉取 HTTPS 订阅，不信任用户额外安装的证书。
- 不写明文密钥日志，不接入统计或崩溃上报。

FakeIP 默认关闭。DNS 竞速（两条 DoH 同时问）默认开启，因为两条都是加密的。系统里还需要打开「始终开启的 VPN」和「封锁没有 VPN 的连接」，应用自己做不到进程被杀掉之后的锁定。

## 构建

需要 JDK 21 和 Android SDK 35。

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew test assembleDebug
```

调试 APK 在 `app/build/outputs/apk/debug/`。没有 AAR 时也能编过。单元测试覆盖订阅解析、配置里的安全字段、去重和延迟算法，不需要设备。

GitHub Actions 同样会跑 `test` 和 `assembleDebug`。

链入核心：

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
./scripts/build-libbox.sh
./gradlew assembleDebug
```

`build_libbox` 要求 OpenJDK 17 和 NDK 28.0.13004108。细节见 [docs/构建libbox.md](docs/构建libbox.md)。

## 已经能用

- 工程可以编出 debug APK。
- 从 HTTPS 链接或剪贴板导入订阅。能解析 sing-box JSON、Base64 的 v2ray 分享链接（vless、vmess、trojan、ss、hysteria2、tuic），以及 Clash YAML 里的 `proxies` 段。
- 节点去重、按订阅增量更新、ETag / If-Modified-Since。
- 节点列表、手动选择、自动选择、有界并发的延迟测试和平滑。
- 按安全默认生成 sing-box 1.14 配置，并缓存结果。
- 订阅和配置加密后存在本机。
- VPN 服务、全隧道策略、libbox 适配代码已经接上。有 AAR 时走官方核心的 URLTest 和 TUN；没有 AAR 时连接会失败并说明原因。
- 应用内日志：级别过滤、搜索、清空、导出。导出前再次脱敏。正式包只留一个小的内存环。
- 规则集：从 HTTPS 添加 `.srs`，校验 SHA-256，指定直连、代理或拦截。三条建议要手动点了才下载。
- 订阅自动更新默认关闭。打开后由 WorkManager 按 6 / 12 / 24 小时刷新，失败留下旧节点。
- 流量和连接页面。有 libbox 时显示速度、累计流量和活动连接，并能关闭一条连接。
- 快捷设置磁贴和桌面小组件，只显示连上了没有，不显示节点。
- 可选的生物识别或设备密码锁。
- V2Board / Xboard 面板登录、查看套餐和流量、导入订阅、本地退出。
- 泄漏自检、链式代理、默认防截屏、uTLS / ECH / 后量子曲线、密码备份。
- 策略组（urltest 和故障转移）、本机流量历史、省电、二维码、手动节点、多配置、深色模式和中英界面。宽屏用侧边栏。
- 安全页：始终开启 VPN 的检测和引导、可选分流 DNS、TLS 分片、多路复用填充、端口跳跃、阻断 QUIC、胁迫密码和一键清除。核心跑在单独进程。威胁模型和隐私政策在 `docs/`。
- 自动选择看延迟、丢包、抖动和测到的下行。换 Wi-Fi 和蜂窝时重连。TCP Fast Open、Multipath TCP 和 Hysteria2 带宽默认关闭。发布包开 R8，并按 ABI 分包。
- 首次说明、节点搜索和收藏、开机或不可信网络自动连接（默认关）、分享导入、自定义规则、可选原始配置、面板公告和本地到期提醒、脱敏崩溃记录、加密 WebDAV。电视用同一套界面。
- 模块边界检查、解析器随机输入测试、Jacoco 报告、Dependabot，以及单独的密钥扫描、CodeQL 和 govulncheck。说明见 `CONTRIBUTING.md` 和 `docs/adr/`。

## 还是骨架

- 没有 AAR 就不会真正转发流量，流量页也没有实时数字。
- 核心没运行时，延迟测试是 TCP 握手，不是协议握手。
- 规则集默认一份都不带。直连要用户自己添加，流量仍然先进入隧道。
- 没有按应用分流。这是故意的。
- 应用锁不绑定 Keystore 的用户认证，否则后台刷新和始终开启的 VPN 会解不开配置。
- 面板只接了 V2Board / Xboard 这一套接口。退出不会通知服务端。
- 没有发布签名。
- sing-box 1.14.9 没有负载均衡出站，这个策略组只保存，不写进配置。

## 模块

`:app` 界面，`:tunnel` VPN 服务，`:storage` 加密存储，`:subscription` 解析和配置，`:core-api` 与 Android 无关的合同和算法，`:core-stub` / `:core-libbox` 两种引擎实现。阅读顺序写在架构说明里。

## Windows 桌面版

同一套订阅和配置逻辑也有 Windows 窗口。做法、管理员要求和核心获取见 [docs/Windows桌面版.md](docs/Windows桌面版.md)。

## 许可证

GPL-3.0。全文见 [LICENSE](LICENSE)。libbox 来自同样是 GPL 的 sing-box，只通过官方标签构建，不把别人的客户端代码抄进来。
