# 内置 17K 精选验收工具

这是开发者维护工具，不在 Android 主线程或应用启动时执行。它复用应用 `Source` 和 `CuratedWebsiteAdapter`，不会关闭 DNS 公网过滤、证书或域名校验。输入必须是有权使用、按网站规则取得的 17K 官方免费区 HTML；不得提交小说正文或登录材料。

编译前先构建 Full Debug。使用包含应用编译类及 OkHttp、Okio、Kotlin、jsoup、org.json、Android API stub 的 JVM classpath；真正的 org.json JAR 必须在 android.jar 前。以下 `<classpath>` 需替换为本机 Gradle 已解析的 classpath：

```powershell
javac -encoding UTF-8 -cp "<classpath>" -d work/builtin-audit tools/builtin-audit/BuildCurated.java tools/builtin-audit/CheckCuratedTail.java
java -cp "work/builtin-audit;<classpath>" io.qidu.BuildCurated work/builtin-result work/17k-free-list.html
java -cp "work/builtin-audit;<classpath>" io.qidu.CheckCuratedTail work/builtin-result
```

第一步有限采样免费区书目，逐本验证本地检索、真实目录和首个免费章节，生成报告；第二步检查末个免费章节并排除失败书目。原始正文仅用于内存解析，不会写入报告或安装包。每次运行都有访问量，应遵守站点规则，避免重复无意义运行。

最终人工检查 `live-report.json`、`tail-report.json` 和 `builtin-sources.json`，确认分类、失败记录、书目范围及限速。不要只根据 `verification` 标记认为全本已验证；首末抽样不等于验证所有章节。确认后才将最终清单复制到 `full/assets/builtin-sources.json`，运行应用的内置生命周期、适配器和 UI 回归。工具不会自动替换正式清单。
