# TLS 公网复测工具

`TlsAudit.java` 调用正式 `NetworkDiagnostics`，使用系统 DNS、逐项公网地址检查、域名 SNI、证书与主机名校验。每个地址每种模式只测试一次，不重试，不自动替换 DNS、改用 IP URL 或修改系统网络。

用 Full 编译产物以及 okhttp、okio、kotlin、jsoup、org.json、android.jar 组成 JVM classpath，编译为 `io.qidu.TlsAudit` 后执行：

```text
java -cp <编译输出与依赖> io.qidu.TlsAudit report.json https://example.com/
java -cp <编译输出与依赖> io.qidu.TlsAudit tls12.json https://example.com/ TLS12
```

默认依次执行 DNS、TLS 自动、TLS 1.2、TLS 1.3、HTTPS。HTTPS 只检查最多64KiB传输并丢弃正文，不验证书源解析，不导出小说正文。报告包含目标（查询参数隐藏）、UTC时间、运行环境、分项状态和诊断记录。状态0/1/2代表正常/警告/失败。

状态分类修正后可用 `io.qidu.TlsAudit --reclassify report.json` 重新计算既有报告状态，不再访问网站；保留原始文字、请求时间和 `statusAtCapture`，新增分类更新时间。

这是开发机 JVM 结果，不能代替 Android 的系统信任库、Conscrypt、Wi-Fi/VPN、MTU或手机实测。TLS专用分项不发送HTTP，HTTPS分项使用业务客户端的平台扩展与HTTP/1.1。分项差异本身不足以确定运营商、路由器或站点责任。
