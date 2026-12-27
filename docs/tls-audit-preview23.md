# TLS 全链路审计与测试范围（preview23）

本轮按常见故障类别检查现有请求架构、补充真实本地握手及公网对照，修复已证实的配置/诊断/重试缺陷。**不等于穷尽所有设备、站点、中间设备的故障，也没有证明 Mate 50 的笔趣阁7或jsDelivr已恢复。**

## 已检查的链路

| 环节 | 代码检查与验证 | 结论及边界 |
| --- | --- | --- |
| URL / 端口 | HTTPS、443、域名URL，拒绝账号密码、原始IP与非HTTPS；重定向重新校验 | 不用IP URL替代域名，不通过HTTP降级排错 |
| DNS / SSRF | 系统DNS、Android默认Network.getAllByName；逐项检查A/AAAA、IPv4映射及保留地址；每次跳转重新解析 | 合规地址逐个固定连接；198.18/15等不会连接；公共DNS仅诊断 |
| 缓存 / Rebinding | 应用无DNS结果缓存；地址健康排序只作用于本次解析结果 | 系统/路由器缓存无法从开发机替手机清除；不把旧公网IP作为回退 |
| 网络 / VPN | DNS与Socket绑定同一默认Network，网络变化终止旧请求 | 不选择底层Wi-Fi绕过VPN；新增原始诊断Socket的取消/切网关闭 |
| IPv4 / IPv6 | 分地址、分协议族测试及有限地址切换 | 不直接禁用IPv6，不将某个IPv6失败扩大为整个站点失败 |
| TCP / 连接池 | 每次地址尝试为独立连接池，请求后回收；连接、读取、调用分别有时限 | 不会复用上一网络连接。新建连接仍持续RST时，不能断言是连接池问题 |
| SNI / Host | URL始终保留域名，独立固定拨号IP；真实本地服务器核对SNI和HTTP Host | 本地TLS1.2/1.3握手均核对域名，未删除SNI |
| TLS版本 | 统一TLS1.2/1.3策略，新增两种版本的独立诊断按钮 | 不启用TLS1.0/1.1；分项结果不会自动改变业务策略；设备未启用版本不能据此判站点坏 |
| 密码套件 | 基于OkHttp现代策略，移除其中残留的3DES等过时候选；诊断与业务采用同一允许集合 | 保留系统可用集合的交集，不启用弱套件以换取连通 |
| 信任链 / 域名 | 平台信任库，保持主机名校验；原始TLS诊断新增显式HostnameVerifier检查 | 未加入信任所有证书、未知根证书、固定站点例外或自定义跳过校验 |
| 证书有效期 | 分别识别过期、尚未生效、域名不匹配、证书路径验证异常；记录设备UTC时间 | 设备时间是否真实准确仍需手机核对；不会自动修改时间 |
| 中间证书 / CA | 本地真实测试完整链成功、缺少中间证书/未知CA失败 | 不从不可信地址自动补证书；由站点修复完整链或系统更新信任库 |
| 双向TLS | 本地服务器要求客户端证书时，未授权客户端不能取得正文 | 应用未实现客户端证书授权接入，不伪造证书或绕过授权 |
| HTTP / ALPN | 业务仍使用HTTP/1.1；TLS层探测不发HTTP，HTTPS分项使用业务客户端的平台扩展 | 两种探测不能视为完全相同的ClientHello；未将HTTP/2或浏览器TLS指纹作为已验证修复 |
| UA / Cookie / Referer | 检查统一请求入口与阶段 | 这些是HTTP层信息，不能修复尚未完成的TLS握手；403、JSON及规则错误独立处理 |
| 重试 / 取消 | 重置/超时/EOF有限重试及地址切换；证书与明确协商永久错误不重试；队列也检查嵌套原因 | 不无限重试，不在证书错误后切地址尝试绕过验证 |
| 系统代理 | Wi-Fi诊断显示系统HTTP/PAC与Java代理配置；业务明确NO_PROXY | **当前未完整支持系统HTTP/SOCKS代理。** 依赖代理才可上网的网络仍可能失败；NO_PROXY不等于绕过系统VPN |
| MTU / 防火墙 / 认证网络 | 已有链路MTU、默认路由、联网验证和认证网络快照 | 未连接手机，未抓包；无法判定PMTU黑洞、MSS、中间设备RST、运营商或站点责任 |

## 本轮实际修复

1. 独立TLS诊断以前使用默认SSLSocketFactory及其默认协议/套件，与正式OkHttp配置不一致。现在使用业务TLS工厂、共享现代策略、SNI、HTTPS端点校验和显式域名验证。TLS专用分项仍不代表完整HTTP请求，请结合HTTPS测试。
2. `CertPathValidatorException`等证书路径异常以前未被证书原因检测完整覆盖，若外层同时带重置消息可能误判为可重试。现在证书原因优先，前台与下载队列均停止此类重试。
3. 握手超时、EOF、协议版本拒绝、SNI/ALPN明确拒绝、客户端证书要求等新增有依据的分类。无法确认的握手失败保留“原因未确认”，不凭重置断言VPN、路由器或站点责任。
4. 原始TCP/TLS探测以前未登记到取消/切网跟踪中。现在主动关闭Socket，不等待读取超时，也不继续沿用旧网络。
5. OkHttp4.12现代候选列表仍含3DES，移除该候选。并无证据表明此前实际连接协商过3DES；这是一项防御性配置收紧。
6. 增加TLS版本、密码套件、提供程序工厂、SNI、设备UTC时间、握手耗时、通过验证的证书链长度与有效期。校正诊断状态分类，协议说明或HTTP200不会被当作失败。

## 自动化验证

Full Debug与Release各285项、Lite63项通过；包含新增18项Full测试。TLS本地测试使用真实回环TLS服务器与隔离的测试CA，不只是注入异常文字；测试路由与CA只存在于测试代码，不打入生产策略。

- TLS1.2/1.3真实握手、SNI及Host与原域名一致。
- 错域名、未知CA、过期、尚未生效证书被拒绝，且不按瞬断重试。
- 缺少中间证书失败，完整证书链成功。
- 无共同TLS版本失败，不降级到旧协议。
- 要求客户端证书的服务不向未授权客户端返回内容。
- 真实握手停滞超时、提前断连有明确阶段及有限重试。
- 原始Socket取消/网络切换关闭；TLS分项模式隔离；诊断状态与UI入口。
- 保留既有DNS保留地址、重绑定、重定向、双栈回退、缓存、源数据与下载队列回归。

Robolectric会在开发JVM安装全局Conscrypt，曾与缓存的JDK TLS提供程序产生混用。新TLS夹具显式使用SunJSSE并在测试后恢复提供程序顺序，以保证测试服务器/客户端一致；**这仅是测试隔离，不是替换Android安全提供程序的生产修复**。Mate50/Android系统信任库和OEM实现仍需真机证据。

## 真实公网对照（2026-12-27）

环境为Windows开发JVM21，系统DNS，应用HTTP代理策略为直连；操作系统/VPN路由未修改。不是手机Wi-Fi或手机VPN测试。每地址每模式只测一次，无自动重试；未保存响应正文。时间与原始日志见[同批JSON报告](tls-audit-preview23/)。

| 目标 | DNS | TLS1.2 / TLS1.3 | HTTPS | 结论 |
| --- | --- | --- | --- | --- |
| example.com | 2个IPv4、2个IPv6均公网 | 两版本均有真实成功；各有一个IPv6在TCP阶段超时 | 4个地址本轮均HTTP200 | 证明开发栈可协商两版本，且单地址有波动；不能声称所有分项全通过 |
| www.17k.com | 返回8个公网IPv4 | 每版本抽测前4个地址均成功 | 抽测4个均HTTP200 | 本轮传输通过；其余4个未逐个测，不代表书源解析或所有章节验收 |
| cdn.jsdelivr.net | 4个IPv4、4个IPv6均公网 | 两版本8个地址均握手重置 | 8个地址均在TLS阶段失败 | 没有证据表明禁用TLS1.3即可修复；尚未取得JSON |
| www.biquge7.xyz | 系统解析失败 | 未进入握手 | 未发送HTTP | 开发机与手机录屏失败阶段不同，不能相互代替 |

Google公共DNS对照仅查询笔趣阁7的域名A/AAAA，两次均超时，未取得可信对照结果。未拿返回地址去替换系统DNS，也未强行连接。

最初报告捕获时，新增“HTTP 协议”说明触发了旧状态分类器的笼统前缀判断。修正后使用同一生产分类函数重新计算状态，保留 `statusAtCapture`、原始证据及请求时间，并记录 `classificationRecomputedAt`；没有伪造或重复请求。17K无IPv6记录显示待测警告，不是TLS失败。

## 修改文件

运行时：`TlsPolicy.java`、`TlsFailures.java`、`Source.java`、`NetworkTransport.java`、`NetworkRoute.java`、`Repository.java`、`NetworkDiagnostics.java`、`DownloadQueue.java`、`FullMain.java`（均在`full/java/io/qidu`）。

测试：`TlsFixtureProvider.java`、`TlsPolicyTest.java`、`TlsHandshakeTest.java`、`RepositoryDiagnosisTest.java`、`NetworkRouteTest.java`、`NetworkDiagnosticsTest.java`、`NetworkDiagnosticsUiTest.java`（均在`full/test/io/qidu`）。

维护工具：`tools/tls-audit/TlsAudit.java`与README。另更新版本信息、项目README及本报告。不修改数据库结构、来源资产、用户进度或下载记录。

## 真机尚未完成的验收

当前ADB没有已授权设备，未在Mate50安装、抓包或证明恢复访问。请用新版“书源管理 → 网络诊断”对同一地址分别执行DNS、TCP、TLS1.2、TLS1.3和HTTPS；Wi-Fi/VPN分别保存报告。报告应保留设备UTC时间、DNS结果、SNI/提供版本、失败阶段与实际IP。只有这组同环境证据才能进一步判断版本差异、路径变化或目标站点故障，不能承诺任意网络握手永不失败。

平台参考：[Android安全网络协议文档](https://developer.android.com/privacy-and-security/security-ssl)说明证书链、缺失中间CA、主机名校验与安全实现原则。本轮未采用信任所有证书、跳过域名校验或手动信任未知CA等方式。

发布构建：preview23 / versionCode26；最终版本51项定向复测通过，Release lint、签名与ZIP对齐校验通过；签名与旧正式版一致。不要先卸载或清除数据。
