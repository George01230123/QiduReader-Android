# 仓库更新修复记录

截图显示 jsDelivr 的 DNS 已返回公网 IPv4/IPv6，连接在 TLS 握手阶段重置；这次截图不是 198.18.0.10 的 SSRF 拦截。不能仅凭该日志确定是服务器、运营商、路由器或手机造成的。

本机 2026-12-25 使用 curl 直连（显式不使用代理）的 HEAD 检测：

| 地址 | 结果 |
| --- | --- |
| jsDelivr tickmao full.json | curl 35，Connection reset，未收到 HTTP 响应 |
| GitHub Raw tickmao full.json | curl 35，Connection reset，未收到 HTTP 响应 |
| aoaostar 71e56d4f.json | HTTP 200，Content-Length 173127 |

HEAD 结果仅验证连接及响应头，不证明 JSON 下载、解析或手机 Wi-Fi 已通过。没有自动替换域名、DNS、代理或证书校验。

代码修复：

- 移除统一传输层强制将读取超时压到 6 秒的配置，保留调用方指定的仓库 25 秒读取超时；请求总预算及连接超时仍有上限。此修复针对慢速读取，不声称能解决 TLS reset。
- 保留已有的合规 IPv4/IPv6 地址轮换及证书校验；双栈回归包含真实本地 TLS reset 后切换地址的测试。
- 仓库单项失败状态独立保存，并提供重试；取消操作不会继续检查后续仓库。
- 仓库列表显示路径，区分同一域名下不同仓库文件。
- 批量操作命名为“检查全部仓库（不导入）”，避免丢弃读取结果后虚报更新成功；导入仍需逐仓库预览确认，失败保留原数据。

本次修改：`NetworkTransport.java`、`FullMain.java`、`NetworkRepairTest.java`、`NetworkDiagnosticsUiTest.java`。最终 Debug/Release 各 208 项测试通过，0 failure/error；两个 APK 变体构建成功。release 为未签名本地构建，本次未发布 GitHub。

仍未解决：开发机对 jsDelivr 和 GitHub Raw 的直连 TLS reset；未在用户 Mate 50 上验证。应用侧修复不能保证网络路径恢复。
