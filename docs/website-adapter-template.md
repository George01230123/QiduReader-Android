# 网文网站适配器标准模板

以后新增网站时，先运行：

```powershell
python tools/adapter-template/generate_adapter.py https://example.org `
  --name "示例小说站" --category "玄幻奇幻" `
  --out work/adapters/example-org
```

生成目录包含：

- `adapter-config.json`：网站地址、分类、HTTPS 安全策略、搜索/详情/目录/正文/分页规则和测试状态。
- `Example_orgAdapter.java`：统一 `WebsiteAdapter` 接口实现，复用现有安全 Legado 解析器。
- `Example_orgAdapterTest.java`：七个可执行的合成夹具测试，覆盖搜索、详情、目录顺序和去重、正文清理和错误页、分页越界和循环、JSON 正文分页、UTF-8 和实体保留。
- `resources/adapters/example.org/fixture-source.json` 与 `fixture-pages.json`：本项目原创的合成规则和 HTML/JSON 样本，仅供离线契约测试。
- `README.md`：来源、版本和启用前检查清单。

生成器要求 HTTPS 域名形式，拒绝 IP、本地网络后缀、畸形标签、控制字符、反斜杠、账号密码和非 443 端口；基础地址不接受查询参数或片段。生成阶段不联网，不能确认某个域名的 DNS 或可访问性，运行时仍由现有网络层检查全部 DNS 地址并保持证书验证。它不会猜目标网站选择器、执行脚本、添加请求头、绕过登录或把模板标成成功。

生成的 Java 测试不再是跳过执行的占位测试。它通过 `Source.PageReader` 注入本地样本，任何未提供的 URL 或其他域名都会立即失败，不会回退到真实网络。合成测试通过只说明接口和通用解析链能运行；`adapter-config.json` 的真实网站规则仍为空、测试状态仍为 `pending`，正式书源仍保持未启用和未验证。

运行生成的测试：把适配器 Java 放入 `full/java/io/qidu`，测试 Java 放入 `full/test/io/qidu`，把生成的 `resources/adapters` 复制到现有的 `test/resources/adapters`，然后执行（替换类名）：

```powershell
.\gradlew.bat --offline -Pfull -PreaderUiTests testDebugUnitTest --tests io.qidu.Example_orgAdapterTest
```

实际网站适配需要把经过授权的页面快照和真实规则另存为测试素材，增加对应断言，再按网站条款进行有限真实测试。不要把合成规则导入正式书源库。只有搜索、详情、目录和正文都记录真实成功，才能把配置状态改成 `verified`。UTF-8 夹具测试不替代 GBK/GB2312 等网络响应解码测试。

标准适配器接口固定为：

```text
info()
search(keyword)
details(bookUrl)
catalog(bookUrl)
chapter(title, chapterUrl)
```

适配器不得写入书架、阅读进度、章节缓存或下载队列；这些状态由现有 `Library` 统一管理。跨域链接、错误页、验证码页、付费页、空正文、重复章节和分页循环必须返回失败，不能被当成正文成功。
