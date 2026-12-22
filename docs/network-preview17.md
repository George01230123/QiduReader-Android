# QiduReader preview17 网络专项审计

## 根因与关键改动

preview16 关闭了 OkHttp 的自动路由重试，却把完整 DNS 地址列表交给一次请求；外层重新请求又从列表首项开始。因此 IPv6 在 TLS 握手时 reset 后，会重复相同地址，IPv4 没有得到尝试。这是应用缺陷，不能归咎于 Wi-Fi。

NetworkTransport 现在从当前请求经 SSRF 校验的 DNS 地址中选择单个地址建立连接，按 IPv4/IPv6 交错顺序逐项尝试；保留 URL 原始域名、SNI、证书与主机名验证。连接 reset、连接超时或包装在 TLS 异常中的传输错误可以回退；证书与主机名错误停止。全部地址尝试后最多额外两轮，下载队列自行拥有重试预算时不叠加轮次；请求总预算 90 秒。

采用有界顺序交错回退，并非 RFC 8305 完整并发竞速。TCP 超时上限 3 秒，读取/握手超时上限 6 秒；没有永久禁用 IPv6。所有安全错误与规则错误保留原分类。HTTP 408/5xx 在无 Retry-After 时有限退避；429 不做传输层立即重试，既有下载队列保留冷却机制。尚未实现按服务器 Retry-After 精确调度持久下载任务。

AddressHealth 仅记录近期成功地址偏好两分钟，最多 128 个主机；只能提升本次 DNS 仍返回的地址，不新增 DNS 地址。网络可用、丢失或链路属性变化会清空偏好。应用不绑定历史 Network 对象。

NetworkDiagnostics/FullMain 新增 DNS、IPv4、IPv6、TCP、TLS、HTTPS、仓库、完整诊断按钮；按 IP 显示结果，HTTPS 传输与书源 JSON 兼容性分开。WifiDiagnostics 显示接口、链路地址、MTU、默认路由和 DHCP 信息，并明确区分配置与实际可达性。PublicDnsDiagnostics 删除固定 DNS 服务 IP，仍通过系统 DNS 与安全检查连接查询服务，结果仅用于诊断。

修改文件：build.gradle、AddressHealth.java、NetworkTransport.java、DownloadApp.java、NetworkDiagnostics.java、FullMain.java、WifiDiagnostics.java、PublicDnsDiagnostics.java，以及 DualStackTest、NetworkDiagnosticsTest、NetworkDiagnosticsUiTest、WifiDiagnosticsTest。

## 实际网络证据

2026-12-22 开发机直连 curl：example.com IPv4/IPv6 均 HTTP 200；jsDelivr 同一目标仓库 IPv4/IPv6 均在 TLS 完成前 reset。应用实际传输代码访问 example.com 成功；访问 jsDelivr 已交错尝试全部 8 个公网地址，全部 TLS 阶段 reset，约 7.9 秒结束。未取得仓库 JSON，不宣称仓库更新或真实小说在线阅读已恢复。

## 验证与限制

自动测试包括：双向 IPv4/IPv6 回退、真实本地 TLS 握手重置后回退并通过域名证书验证、证书错误不放行、DNS rebinding、保留地址拦截、取消、503 限次重试、429 不高频请求、地址偏好不引入旧 DNS 地址、网络切换清除偏好、独立诊断按钮及既有缓存/更新失败数据保护。

本地 TLS fixture 通过测试专用 SocketFactory 把模拟公网路线映射到环回测试服务器；生产代码没有对应绕过。

未连接用户 Mate 50，未实测其私人 DNS、路由器、IPv6 RA、防火墙、PMTU 黑洞、MSS、丢包或运营商路径；这些不能由只读链路快照判定。网络切换下载中断及恢复通过现有队列和模拟网络回归验证，不能替代物理 Wi-Fi/移动网络切换测试。JSONPath 仍为有限安全子集，HTTP 明文、跨域跳转、脚本书源保持拒绝。


最终验证：Full Debug/Release 各 192 项通过，Lite Debug 63 项通过，Windows Node 12 项通过。preview17 签名 APK（io.qidu.full，versionCode 20）通过证书指纹、zipalign 和 Android 15 模拟器覆盖安装/启动验证。SHA-256：edf72f5dee649625f52b798edfe66afbf00395c9ca5cf7d364911a5fcfac8c8c。
