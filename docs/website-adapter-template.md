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
- `Example_orgAdapterTest.java`：搜索、详情、目录、正文、分页、编码六类契约测试骨架。
- `README.md`：来源、版本和启用前检查清单。

生成器只接受 HTTPS 公网域名，不会自动访问网站、猜选择器、执行脚本、添加请求头、绕过登录或把模板标成成功。规则填写完成后，必须使用授权且可重复的 HTML/JSON 夹具运行离线测试，再按网站条款进行有限真实测试。只有搜索、详情、目录和正文都记录成功，才能把配置状态改成 `verified` 并导入书源管理中心。

标准适配器接口固定为：

```text
info()
search(keyword)
details(bookUrl)
catalog(bookUrl)
chapter(title, chapterUrl)
```

适配器不得写入书架、阅读进度、章节缓存或下载队列；这些状态由现有 `Library` 统一管理。跨域链接、错误页、验证码页、付费页、空正文、重复章节和分页循环必须返回失败，不能被当成正文成功。
