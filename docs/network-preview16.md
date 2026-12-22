# 栖读 Full 0.4.0-preview16 网络修复与验证

## 网络系统深度修复（2026-12-22）

本轮修复统一了在线请求入口，保留系统 DNS、公网 IP SSRF 校验、HTTPS 证书/主机名验证和 SNI。每次重定向重新解析并校验目标；TCP reset、DNS 非公网、TLS、HTTP 状态和内容解析分别记录。连接池按请求隔离，瞬时连接错误最多有限重试；下载队列已有重试预算时不再叠加底层重试。

诊断页增加 Wi-Fi/移动网络/VPN/联网验证、系统 DNS、私人 DNS、HTTP/PAC 代理状态、IPv4/IPv6 TCP/TLS/HTTP 结果、脱敏报告复制和可选公共 DNS 对照。公共 DNS 结果只用于对照，不会替换系统 DNS 或进入业务连接。出现 198.18.0.10 等保留地址时继续拦截，并提示检查私人 DNS、路由器 DNS 或网络映射。

在线正文支持响应头和 HTML meta 的 UTF-8、GBK/GB2312/GB18030 识别；安全子集增加有限 JSONPath 字段、下标和通配符。脚本、过滤表达式、登录和自定义请求头仍拒绝。Cookie 仅在进程内按主机隔离，不写入磁盘或日志。仓库写入失败会回滚；网络失败不会修改已有书源、正文缓存、进度或下载任务。

验证：Full Debug/Release 各 178 项单元测试通过；Full Debug/Release APK 构建通过；Lite Debug 41 项单元测试通过并构建通过；Windows Node 阅读测试 12 项通过。开发机直连 jsDelivr 仍在 TLS 前 reset，不能据此声称华为 Mate 50 的 Wi-Fi 已恢复；真实手机仍需从网络诊断页采集脱敏报告并复测书源搜索、目录、正文和下载。

## preview15 基线审计（历史记录）

## 根因判断

### 书源仓库样本

附图中的 jsDelivr A/AAAA 地址全部被程序记录为“公网允许”。TCP 连接尝试开始，但没有 HTTP 状态或 TLS 握手记录，异常为 SocketException: Connection reset。这证明该请求失败发生在 TCP 连接阶段，当前证据不支持“公网 IP 被安全规则误拦”或 JSON 解析错误是这次失败根因。

在本地开发机以 curl --noproxy "*" 强制直连、分别固定截图中的 IPv4/IPv6 IP 后复测，连接仍在 TLS 前 reset，部分 IPv4 超时。GitHub Raw 备用地址在同一台机器也 reset。该机器测试结果说明开发机当前出口无法完成这些目标的 HTTPS 连接，无法据此区分 CDN、运营商或边界网络哪个设备主动重置，也不能代表用户手机的网络路径。

### 在线阅读

原报错显示安全规则拦截，但没有对应本次在线 URL 的详细诊断，所以无法确认它是否来自相同 DNS 结果。已补充可在应用里对精确 URL 复测的分阶段工具，以报告 DNS 返回值、IP 判定、TCP、TLS 和 HTTP/JSON 结果。Android 模拟器在本次检查时没有 active default network，故模拟器的在线请求实测止于 DNS，不能声称用户手机已恢复在线阅读。

## 代码调用链

- 仓库更新：FullMain.repositories → Repository.load → 手动处理最多 3 次同主机 HTTPS 重定向 → RuleStream 验证下载 JSON。
- 在线搜索、目录和章节：FullMain → Library/Source.page、Source.text 或 Source.downloadText → Source.client。
- 两类网络请求最终使用 OkHttp、系统 DNS、公网 IP 校验以及默认 TLS 证书验证。Source.client 禁用代理和自动重定向。Repository 每跳重新执行 DNS/IP 校验，并保留主机名、SNI 和证书校验。
- Full Manifest 已声明 INTERNET、ACCESS_NETWORK_STATE，禁止明文流量。仓库没有 networkSecurityConfig 覆盖。Android Full 使用 Java/OkHttp，不使用 Rust reqwest。Windows 本轮未修改。
- 原错误映射把 Connection reset 放在泛化网络错误里。另一个实际逻辑风险是线上 Source.client 默认关闭 OkHttp 路由重试，仓库客户端则允许其有界重试。

## 改动内容

- Repository.explain 区分 TCP reset、TCP connect 失败、DNS、TLS、HTTP 状态和公网安全拦截。
- 线上 OkHttp 允许默认有限路由重试，仍受 14 秒 call timeout 约束。没有无限重试。
- 对 192.0.0.9/32 和 .10/32 的已分配特例保持公开可达；检查 RFC 6052 标准 NAT64 前缀里的嵌入 IPv4，并拒绝内网和保留 IPv4。普通私网、环回、链路本地、文档、基准测试、组播和未分配地址仍拦截。
- 增加“书源管理 → 网络诊断”。逐项测试 A/AAAA、所有 DNS 结果的安全判定、最多 4 个同族 TCP 地址、每族一个带 SNI 和主机名验证的 TLS 握手、固定到同一已校验 IP 的 HTTPS 状态和实际 JSON 解析。HTTP URL、跨域自动跳转和未通过 IP 验证的地址不会访问。长按/分享诊断内容前应检查，因为其中包括原始 URL。
- 书源仓库支持增加同一 tickmao/Novel 上游的 GitHub Raw 备用直链。备用与主地址由用户分别选取，仍经过 HTTPS、DNS/IP 校验、全 JSON 校验和导入确认，不静默接受任意镜像。
- 更新下载错误文案时保留 HTTP 408、429 和 5xx 的原有重试判定。

## 验证记录

- Full Debug 与 Release 各 154 项测试通过，0 失败，0 跳过。
- Lite Debug 63 项通过。
- Windows 阅读 Node 测试 12 项通过，Windows 工作树未修改。
- 单元测试覆盖原截图中的 8 个 CDN 地址均通过公网校验、私网及保留地址拦截、标准 NAT64 公私地址、重置错误分类、HTTP 403/404/429/5xx 分类、限次重试、JSON 解析和网络诊断入口。
- 实际开发机无代理直连：系统解析成功；截图中的 jsDelivr IP 在 TLS 前 reset/timeout；GitHub Raw 同样无法握手。未标记为 CDN 服务器或用户运营商单一根因。
- 模拟器实际安装签名匹配的 Full 后确认诊断 UI 可打开，但模拟器报告无默认网络并返回 DNS 失败。实际用户手机的 IPv4、IPv6、仓库更新、在线书籍和下载成功尚未验证。

## 最小修复方案之后的待办

请在无 VPN/代理的真实手机网络中从“书源管理 → 网络诊断”运行截图里的 URL，再独立尝试 GitHub Raw 地址。如果手机诊断仍是 TCP reset，优先检查手机所属普通网络到对应 IP 的 TCP/443 路径。若诊断显示安全拦截，请保留 A/AAAA 和完整 URL 打码后的报告，用于确认是哪一个地址被拒绝。