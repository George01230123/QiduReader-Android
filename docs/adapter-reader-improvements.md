# 书源兼容与在线阅读改进

本轮基于 preview18 继续开发，保留现有 Java/Android 架构、书源 ID、目录缓存 ID 和 SQLite schema 4。

## 已修复

- Legado `class.books@tag.a` 这类省略取值后缀的链式选择器采用字段默认值。
- Legado `.0/.1` 索引按各级匹配结果取项，不再错误映射为 DOM 兄弟节点位置。带页眉、说明文字的页面也能按规则取到目标节点。
- 固定文字清理保留大小写，并实际应用到章节正文；保留段落换行。提取时克隆节点，避免改变调用方提供的页面样本。
- 普通在线阅读和下载统一在缓存写入前验证正文，拒绝验证码、错误页面、空白和明显乱码。已有缓存仍优先读取。
- 章节加载失败提供“重试本章”“返回目录”，保留正在阅读的上下文。
- 目录页增加作品信息入口。打开先展示本地资料，用户刷新才请求详情规则；不把详情请求加入目录、正文的必经路径。
- 简介、最新章节随目录 JSON 保存和恢复；更新目录和旧目录迁移保留作者、封面、简介及检测记录，不改变缓存 ID。
- 缺少作品信息规则时，提前给出明确提示，不发起没有规则可解析的请求。
- 标准模板生成七项可执行的合成 HTML/JSON 契约测试及资源文件，替换跳过和恒真断言。生成阶段拒绝本地、IP 和畸形地址；正式配置仍未启用、未验证。

## 验证范围

新增回归先复现失败，再修复并验证：选择器后缀、索引、大小写清理、正文清理、在线缓存安全、目录资料持久化与迁移、离线读取、作品信息入口和章节失败重试。

对历史保存的 858 条候选规则执行 Java `Source` 构造检查，29 条通过。该数字仅表示构造阶段支持，不能代表搜索、目录、正文分页等全链路成功，不能据此自动启用网站。部分可选规则仍可能在具体操作阶段报告不支持。

本轮没有新增完成真实网络全链路验收的网站，没有把合成夹具或离线规则检查登记为网站验证成功。受限制的脚本、复杂选择器、POST 等规则仍需逐项适配；未改变 SSRF、证书和域名校验。手机 Wi-Fi 下的实际阅读体验仍需设备测试。

## 自动化测试结果

| 检查 | 结果 |
| --- | --- |
| Full Debug 单元测试与 Robolectric 界面回归 | 222 项通过，0 失败/错误/跳过 |
| Full Release 单元测试与 Robolectric 界面回归 | 222 项通过，0 失败/错误/跳过 |
| Full Debug APK 构建 | 成功 |
| Lite 单元测试与 Robolectric 界面回归 | 63 项通过，0 失败/错误/跳过 |
| 模板生成器 Python 测试 | 4 项通过 |
| 实际生成的 Java 契约测试 | 7 项通过，使用独立 JVM 和本地夹具 |
| 书源审计工具 Python 测试 | 6 项通过 |
| Windows 现有阅读器回归 | 13 项通过 |

构建日志仍有现有弃用 API 和 Robolectric 图片解码警告，测试未出现失败。本轮同步开发代码，未替换已有 preview18 发布安装包。

## 文件

- `full/java/io/qidu/Source.java`：规则选择、索引及正文清理。
- `full/java/io/qidu/LegadoWebsiteAdapter.java`：详情规则预检查。
- `full/java/io/qidu/Library.java`、`CatalogReview.java`：正文缓存验证和作品资料持久化。
- `full/java/io/qidu/FullMain.java`：作品信息入口和章节失败重试。
- `full/test/io/qidu/RuleCompatibilityTest.java`、`ReadingCacheSafetyTest.java`：新增回归。
- `full/test/io/qidu/WebsiteAdapterTest.java`、`NetworkDiagnosticsUiTest.java`：详情和界面回归。
- `tools/adapter-template/`、`docs/website-adapter-template.md`：可执行模板与使用说明。
