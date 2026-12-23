# Windows 桌面版

航道的 Windows 版和 Android 共用订阅解析、去重、配置生成和安全默认。界面是 Compose Desktop，数据面是官方 sing-box **1.14.9** 的 Windows 可执行文件，不另写一套协议栈。

## 为什么这样做

`:core-api` 和 `:subscription` 本来就不依赖 Android。桌面继续用这两份代码，配置里的全隧道、DNS 劫持、加密 DNS 和 IPv6 地址就不会和手机各写一套。Android 用 `libbox`，Windows 用官方 `sing-box.exe` 子进程，因为 Windows 没有现成的、可核验的 libbox 桌面包。控制流量、连接列表和 URLTest 走只听 `127.0.0.1` 的 Clash API，密钥每次连接现生成。

没有采用 Electron 或另一套语言，是为了少维护一份订阅解析。

## 安全默认

和 Android 一样，这些没有关闭开关：

- 默认 TUN 全隧道，IPv4 和 IPv6 默认路由都进去，`strict_route` 打开。
- DNS 劫持，上游是加密 DNS。
- 订阅和配置用 AES-256-GCM。Windows 上数据密钥再经当前用户的 DPAPI 保护。
- 只拉 HTTPS 订阅。日志先脱敏，只留在内存环里。
- 没有遥测。

FakeIP、局域网共享、系统代理都默认关闭。

## TUN 和管理员

Windows 上创建 WinTUN、写路由和 `strict_route` 防火墙规则需要管理员。请右键「以管理员身份运行」`Hangxian.exe`。

系统代理不需要管理员，但只影响遵守系统代理的程序，所以不是默认。要改，到设置里把接管方式换成系统代理。断开时会关掉当前用户的系统代理。

Android 的「始终开启的 VPN / 未连接阻断」在 Windows 上没有同一套系统开关。TUN 加 `strict_route` 是这里能做的锁定；进程被杀掉之后，系统路由会撤掉，这一点要靠你自己决定是否保持客户端在跑。

## 和 Android 能力的对应

| Android | Windows |
| --- | --- |
| 快捷设置磁贴、桌面小组件 | 托盘图标：打开、连接/断开、退出。托盘不显示节点名。 |
| 开机广播 | 当前用户的「启动」注册表项，默认关。 |
| VPN 授权框 | 没有。TUN 改为要求管理员。 |
| 生物识别应用锁 | 本机解锁密码。Windows Hello 没有接 WinRT，所以没有做。 |
| 按应用分流 | 两边都不做。 |
| 相机扫码 | 桌面用剪贴板和文件导入。二维码编解码库仍在，但不打开摄像头。 |

## 获取核心

仓库不提交 `sing-box.exe`。在 Windows 或本机构建机上：

```bash
./scripts/fetch-windows-core.sh
```

脚本只下载官方 GitHub Release `v1.14.9` 的 `windows-amd64` 包，把 `sing-box.exe` 和同包里的 `libcronet.dll` 放到 `desktop/core/`。该目录已忽略。官方这份压缩包没有单独的 `wintun.dll`，TUN 由核心自己处理。

也可以自己从 [sing-box v1.14.9](https://github.com/SagerNet/sing-box/releases/tag/v1.14.9) 取 `sing-box-1.14.9-windows-amd64.zip`。

## 构建和运行

需要 JDK 21。

```bash
./gradlew :desktop:test :subscription:test :core-api:test
./gradlew :desktop:run
```

打 Windows 便携包：

```bash
./scripts/package-windows.sh
```

产物是带 Windows x64 JRE 的 zip。没有把官方核心打进 git；打包脚本如果本机已经取到核心，会把它放进 zip 的 `core/`。

Compose 的 `packageExe` / `packageMsi` 要在 Windows 上跑。Linux 构建机只能交出便携 zip。

## 数据位置

`%LOCALAPPDATA%\Hangxian\`。可用环境变量 `HANGXIAN_HOME` 改到测试目录。
