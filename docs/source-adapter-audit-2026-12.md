# 书源适配审计与验证记录（2026-12-23）

## 结论

本次为现有 Android Legado 安全子集增加了统一网站适配接口，并把搜索和目录入口接入该接口。没有把任何新网站标为“全链路验证通过”：当前没有可复现的真实网站搜索、目录、正文三阶段成功记录。离线夹具验证不代表网站可访问，所有新增书源仍须由用户自行导入并按网络环境验证。

## 八个仓库的读取结果

| 仓库 | 本机直连结果 | 读取条数 / 说明 |
| --- | --- | --- |
| `legado.aoaostar.com/sources/b778fe6b.json` | HTTP 200，JSON | 3,907；此次读取约 258.7 秒，审计器已增加总读取时限 |
| `legado.aoaostar.com/sources/71e56d4f.json` | HTTP 200，JSON | 22 |
| jsDelivr `full.json` | TLS 建立前 TCP reset | 0（该机开发代理下另行读取的 388 条只用于离线研究，不代表应用或手机网络成功） |
| jsDelivr `full-extended.json` | TLS 建立前 TCP reset | 0（代理研究副本 1,045 条，不作为直连或应用实测） |
| Namo Gitee Pages | HTTP 404 | 0 |
| Coding `e-c` | HTTP 200，但响应为登录提示/错误码 1000 | 0 |
| Coding `tangguo` | HTTP 200，但响应为登录提示/错误码 1000 | 0 |
| Coding `guaner` | HTTP 200，但响应为登录提示/错误码 1000 | 0 |

离线研究副本共 5,362 条：2,462 个域名、3,808 组规则哈希、1,554 条重复规则。初筛得到 858 条不含明显脚本、登录和自定义请求头的候选；这只是静态候选，不表示 Android 规则引擎兼容或网站可用。来源分类大多没有可靠证据：5,221 条未知、76 条女频、51 条轻小说、14 条男频。没有根据网站名猜测并写入类型。

## 代码适配范围

新增的 `WebsiteAdapter` 为每个书源规则 ID 提供搜索、详情、目录和章节接口；`LegadoWebsiteAdapter` 复用既有安全网络和解析实现，`AdapterRegistry` 按 ID 隔离实例。Full 的单源/聚合搜索和目录获取已走适配器接口。正文第一页改为复用既有多页下载解析流程。JSON 分页链接按 JSON 标量读取，并仍经过同域 HTTPS URL 校验。

规则引擎额外兼容常见的 `class.foo.0@tag.p@text` / `id.foo.0@tag.p.1@text` 形式，以及不含正则元字符的固定文字清理后缀。选择器仍限制在安全 CSS 子集；POST、任意正则、JS、登录、自定义头、动态页面和需要授权的站点没有开放。

书源来源、规则摘要、最多三个版本摘要、优先级、分类和检测状态存入独立的 `source-adapter-metadata.v1.json` 侧车文件；书源/下载数据库 schema 不变。备份导入会重置外部检测声明，并清理历史 URL 查询参数。书源更新仍由原 SQLite 事务完成，元数据记录失败不会改写阅读进度、章节缓存或下载队列。

## 网站级测试状态

| 网站 | 分类 | 搜索 | 目录 | 正文 | 状态 |
| --- | --- | --- | --- | --- | --- |
| `www.biquge7.xyz` | 未可靠分类 | 未通过真实适配流程 | 未测 | 未测 | 本机 DNS/连接异常，未加入验证列表 |
| `www.babazw.com` | 未可靠分类 | 未测 | 未测 | 未测 | 本机 robots 探测 TLS 超时，未继续请求 |
| 其他候选 | 未可靠分类 | 未测 | 未测 | 未测 | 无站点完成安全策略核对和三阶段实测 |

没有通过公共 DNS、代理、Cookie、伪造 User-Agent 或绕过 IP 检查来强行完成站点访问。jsDelivr 的代理读取不作为手机 Wi-Fi、系统 DNS 或应用网络结果。

## 自动化验证

新增/扩展的本地测试覆盖 JSON 目录分页、JSON 正文分页与循环/跨域拒绝、Legado 常见选择器链、固定文字清理限制、适配器隔离、章节分页规范化、书源版本去重、元数据导入原子性和敏感查询参数清理。这些是合成夹具，不是 live 网站测试。

Python 仓库审计工具的离线测试：6 项通过。最终 Full Android Debug 和 Release 各运行 206 项单元测试，均为 0 failure、0 error；`assembleDebug` 和 `assembleRelease` 均成功。构建中 Android 图片解码器报告一条既有“不完整输入”日志，但 Gradle 两个变体均以成功退出。

## 文件

- `full/java/io/qidu/WebsiteAdapter.java`
- `full/java/io/qidu/LegadoWebsiteAdapter.java`
- `full/java/io/qidu/AdapterRegistry.java`
- `full/java/io/qidu/SourceRegistry.java`
- `full/java/io/qidu/Source.java`
- `full/java/io/qidu/JsonRules.java`
- `full/java/io/qidu/Library.java`
- `full/java/io/qidu/FullMain.java`
- `full/test/io/qidu/WebsiteAdapterTest.java`
- `full/test/io/qidu/SourceRegistryTest.java`
- `full/test/io/qidu/JsonPaginationTest.java`
- `full/test/io/qidu/SourceTest.java`
- `tools/source-audit/audit.py` 与 `tools/source-audit/test_audit.py`
- `tools/adapter-template/generate_adapter.py` 与 `tools/adapter-template/test_generate_adapter.py`：按 HTTPS 网站地址生成标准适配器包

## 未完成项

本次尚未实现 POST 规则、任意正则安全执行、动态 JS/AJAX/验证码流程、多网站可验证分类库、站点限速策略发现、全链路 live 测试报告和自动备用书源切换。UI 已支持手工分类/优先级、记录导入导出和单条搜索重检；目录与正文仍需要后续逐站验证。因此本报告记录的是基础适配架构与已修问题，不代表达到“多网站大规模适配”最终验收。
