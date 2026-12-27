# preview19：VPN / Wi-Fi 录屏排查与修复

## 录屏证据

| 录屏 | 关键时间 | 实际现象 | 能确定的结论 |
| --- | --- | --- | --- |
| `bfd0…mp4`，状态栏有 VPN 钥匙 | 约 10 秒 | `cdn.jsdelivr.net` 返回 `198.18.0.97`，安全拦截；未建立 TLS、未收到 HTTP | 目标解析到了非公网保留地址；拦截正确。与 VPN Fake-IP / DNS 映射相符，但录屏不能确定具体改写设备或 VPN 配置 |
| `acf4…mp4`，状态栏未见 VPN 钥匙，用户说明纯 Wi-Fi | 约 12–20 秒 | 4 个 IPv6、2 个 IPv4 均轮流尝试，并在 TLS 握手阶段 Connection reset | DNS 返回公网地址，地址切换已执行；不能归因为仅尝试 IPv6，也不是书源 JSON 解析失败 |

VPN 视频实际地址是 `.97`，旧提示中的 `.10` 只是硬编码例子，容易造成误解。仓库列表还显示保存的历史失败，旧界面未标时间和网络，不能把打开列表看到的旧报错视作一次新的 Wi-Fi 测试。

## 修改

- 新增 `NetworkRoute`：每次请求捕获应用当前默认 Android `Network`，通过该网络解析 DNS、创建连接。只选择默认网络，不枚举或选用 VPN 底层的 Wi-Fi。
- DNS 前后、地址尝试前、收到响应及读取完成后检查网络。默认网络回调使旧快照失效，并取消已登记的 HTTP 请求；下一次请求重新捕获网络。取消发生在系统通知到达之后，不能撤回已经发送的数据。
- 业务请求、独立 TCP/TLS/HTTPS 诊断、公共 DNS 对照查询均使用请求网络；公共 DNS 结果仍只作对照，不注入业务解析器。
- 所有 DNS 答案仍逐项做公网校验，选定合规地址后固定连接 IP，每次重定向仍重新检查。`198.18.0.0/15`、内网等目标不会被放行。
- 诊断显示实际被拦截的 IP（提示最多列 8 个，但全部答案均检查），识别整个基准测试保留网段，提示可能的 Fake-IP / DNS 映射。
- “直连”改为“系统路由，可能经过 VPN”。`NO_PROXY` 仅代表没有应用层 HTTP/SOCKS 代理，不能说明未经过系统 VPN。
- TLS 握手开始时明确记录 TCP 已建立。前台和下载队列区分 TLS 重置、证书失败、网络切换、取消及超时；证书错误始终优先且不重试。
- 下载队列对包装在 TLS 异常中的可重试 socket reset 继续使用现有有限退避预算，修复其被一概当成永久 TLS 错误的问题。
- 仓库历史状态标注检测时间与请求网络，避免混淆 VPN 和 Wi-Fi 的结果。
- 合并此前未发布的选择器索引、正文缓存校验、章节失败重试和作品信息改进，见 `adapter-reader-improvements.md`。

## 真实网络验证

在开发机上通过应用 Java 请求栈、`NO_PROXY` 策略执行；不是华为手机环境。每次测试只读取仓库规则，不导入正式数据。

| 地址 | 结果 |
| --- | --- |
| jsDelivr `tickmao/Novel full.json` | 解析得到公网 IPv4/IPv6；各地址在 TLS 阶段重置，未收到 HTTP。约 3.7 秒，未虚报成功 |
| aoaostar `71e56d4f.json` | 下载和解析成功，22 条规则、2 条通过当前构造兼容检查；约 2.8 秒。不能据此认定网站正文均可读取 |
| 官方 GitHub Raw `tickmao/Novel full.json` | 连接或读取超时，约 15.8 秒，未虚报成功 |

## 仍需处理的网络环境问题

应用修复不能让保留 IP 变成合法公网目标。VPN 若使用 Fake-IP，需要在其配置中选择返回真实地址的 DNS 模式（例如支持的客户端中的 `redir-host`），然后重新检测。应用会继续检查所有结果，真实地址若仍非公网也会拦截。不要关闭应用安全校验、证书验证，也不要修改为信任所有证书。

纯 Wi-Fi 的 TLS reset 在开发机也复现，但尚不能区分 CDN、站点、路由器、运营商或其他中间链路。没有采用关闭 IPv6、跳过证书或反复重试掩盖问题。可使用已能访问的仓库或经授权取得的本地 JSON；更新失败不会清除已有书源、进度、缓存和下载任务。

当前没有通过 ADB 连接的设备，未在用户的 Mate 50 / VPN 配置上验证。请覆盖安装后分别测试 VPN 和纯 Wi-Fi，并在“网络诊断”复制新报告；核对新的检测时间和请求网络。不要卸载旧版或清除数据来测试。

## 依据

- [Android Network API：指定网络的 DNS 和 SocketFactory](https://developer.android.com/reference/android/net/Network)
- [Android VPN 路由与按应用设置](https://developer.android.com/develop/connectivity/vpn)
- [Mihomo DNS 模式说明](https://wiki.metacubex.one/en/config/dns/)

## 文件范围

`NetworkRoute.java`、`NetworkTransport.java`、`Repository.java`、`Source.java`、`DownloadApp.java`、`DownloadQueue.java`、`NetworkDiagnostics.java`、`PublicDnsDiagnostics.java`、`WifiDiagnostics.java`、`FullMain.java`；新增网络快照和诊断回归，扩展队列及界面回归。未修改 SQLite schema 或书源数据结构。

## 自动化测试与安装包

- Full Debug / Release 各 245 项测试通过，0 失败、0 错误、0 跳过。
- Lite 63 项、Windows 阅读器 13 项回归通过。
- 模板生成器 4 项、书源审计工具 6 项 Python 回归通过。
- Release 构建和 vital lint 通过；APK 签名和 zipalign 检查通过。
- 版本 `0.4.0-preview19`，versionCode `22`，包名 `io.qidu.full`，大小 4,856,500 字节。
- APK SHA-256：`0827e5d33f226274af2dfad78f558e4ec2708e5a68256328d559511021698e5a`。
- 签名证书 SHA-256 与既有正式版一致：`b02bdaa8811e02512864d8b7cca87e34f5ec6786079af8f99e5e96f1805a1e53`。

构建日志仍有现有弃用 API 和 Robolectric 图片解码警告；本轮没有设备安装、真实 VPN 配置或手机网络成功记录。
