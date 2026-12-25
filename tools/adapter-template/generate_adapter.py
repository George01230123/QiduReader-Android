#!/usr/bin/env python3
"""Generate a QiduReader website-adapter package from one HTTPS site address.

The generator creates a rule/config template and runnable synthetic contract
tests. It never probes a site, invents site selectors, or marks a source live.
"""
from __future__ import annotations
import argparse, json, re
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import urlsplit

FIELDS = {
    "searchUrl": "",
    "ruleSearch": {"bookList": "", "name": "", "author": "", "coverUrl": "", "bookUrl": "", "lastChapter": ""},
    "ruleBookInfo": {"name": "", "author": "", "intro": "", "coverUrl": "", "lastChapter": "", "tocUrl": ""},
    "ruleToc": {"chapterList": "", "chapterName": "", "chapterUrl": "", "nextTocUrl": ""},
    "ruleContent": {"content": "", "nextContentUrl": ""},
}

def slug(host: str) -> str:
    value = re.sub(r"[^A-Za-z0-9]+", "_", host).strip("_") or "site"
    if value[0].isdigit(): value = "Site_" + value
    return value[0].upper() + value[1:] + "Adapter"

def parse_site(raw: str):
    if any(ord(c)<33 or ord(c)==127 for c in raw) or "\\" in raw:
        raise ValueError("网站地址不能包含空白、控制字符或反斜杠")
    value = raw.strip()
    if not re.match(r"^https://[^/]+(?:/.*)?$", value, re.I):
        raise ValueError("网站地址必须是 HTTPS URL")
    parsed = urlsplit(value)
    if parsed.username or parsed.password or parsed.port not in (None, 443):
        raise ValueError("网站地址不能包含账号、密码或非 443 端口")
    host=parsed.hostname or ""
    if len(host)>253 or not re.fullmatch(r"(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}",host):
        raise ValueError("请提供公网域名，不要使用 IP 地址")
    if host.endswith((".localhost",".local",".internal",".lan",".home",".localdomain")):
        raise ValueError("不能使用本地网络域名")
    if parsed.query or parsed.fragment:
        raise ValueError("网站基础地址不能包含查询参数或片段")
    return parsed, value.rstrip("/")


def fixture_data(host: str):
    """Original synthetic material; never downloaded from the target website."""
    source={
        "bookSourceName":"离线合成夹具", "bookSourceUrl":"https://"+host,
        "bookSourceGroup":"仅测试，不可导入正式库", "enabled":False,
        "searchUrl":"/search?key={{key}}",
        "ruleSearch":{"bookList":".book","name":"a@text","author":".author@text","bookUrl":"a@href"},
        "ruleBookInfo":{"name":"h1@text","author":".author@text","intro":".intro@text","coverUrl":"img@src","lastChapter":".latest@text","tocUrl":"a.toc@href"},
        "ruleToc":{"chapterList":".chapter","chapterName":"a@text","chapterUrl":"a@href"},
        "ruleContent":{"content":"article@text","nextContentUrl":"a.next@href"},
    }
    pages={
        "/search":"<div class='book'><a href='/book'>雨停以后</a><span class='author'>作者甲</span></div>",
        "/book":"<h1>雨停以后</h1><span class='author'>作者甲</span><p class='intro'>树叶 &amp; 海风</p><img src='/cover.jpg'><span class='latest'>第二章 灯塔</span><a class='toc' href='/toc'>目录</a>",
        "/toc":"<div class='chapter'><a href='/chapter/1'>第一章 雨停</a></div><div class='chapter'><a href='/chapter/2'>第二章 灯塔</a></div>",
        "/chapter/1":"<article><p>雨停以后，街边的树叶仍然滴着水。</p></article><a class='next' href='/chapter/1_2'>下一页</a>",
        "/chapter/1_2":"<article><p>远处传来脚步声，少年回头看见灯塔的光。</p></article>",
        "/chapter/2":"<article><p>清晨的海风吹过码头，少年沿着石阶慢慢走向灯塔。</p></article>",
        "/denied":"<article>Access denied</article>",
        "/json":json.dumps({"body":"雨停以后，树叶还在滴水。","next":"/json2"},ensure_ascii=False),
        "/json2":json.dumps({"body":"远处传来脚步声，少年回头。"},ensure_ascii=False),
    }
    return source,pages

def write(out: Path, parsed, base: str, name: str, category: str):
    class_name = slug(parsed.hostname)
    source_name = name.strip() or parsed.hostname
    config = {
        "schemaVersion": 1, "adapterVersion": "template-2", "enabled": False,
        "verified": False, "status": "untested", "checkedAt": None,
        "site": {"name": source_name, "host": parsed.hostname, "baseUrl": base, "category": category or "未分类"},
        "transport": {"httpsOnly": True, "allowCustomHeaders": False, "allowLogin": False, "allowJavaScript": False},
        "rules": FIELDS,
        "tests": {"search": "pending", "details": "pending", "catalog": "pending", "chapter": "pending", "pagination": "pending", "encoding": "pending"},
        "notes": ["请填写规则后再导入 Android。生成器不会自动猜测 CSS 选择器。", "真实网站测试必须单独记录 HTTP、解析和授权限制。"],
    }
    (out / "adapter-config.json").write_text(json.dumps(config, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    java = f'''// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

/** Generated adapter shell for {parsed.hostname}. Fill adapter-config.json rules before enabling. */
final class {class_name} implements WebsiteAdapter {{
    static final String HOST = "{parsed.hostname}";
    static final String VERSION = "template-2";
    private final WebsiteAdapter delegate;
    {class_name}(Source source) throws Exception {{
        if (!HOST.equals(source.host)) throw new Source.Invalid("适配器域名不匹配");
        this.delegate = new LegadoWebsiteAdapter(source);
    }}
    {class_name}(Source source, Source.PageReader pages) throws Exception {{
        if (!HOST.equals(source.host)) throw new Source.Invalid("适配器域名不匹配");
        this.delegate = new LegadoWebsiteAdapter(source, pages);
    }}
    @Override public Info info() {{ return delegate.info(); }}
    @Override public java.util.List<BookInfo> search(String keyword) throws Exception {{ return delegate.search(keyword); }}
    @Override public BookInfo details(String url) throws Exception {{ return delegate.details(url); }}
    @Override public java.util.List<Chapter> catalog(String url) throws Exception {{ return delegate.catalog(url); }}
    @Override public String chapter(String title, String url) throws Exception {{ return delegate.chapter(title, url); }}
}}
'''
    (out / f"{class_name}.java").write_text(java, encoding="utf-8")
    test = f'''// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import okhttp3.HttpUrl;
import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

/** Executable SYNTHETIC contracts only. Passing these does not verify the real website. */
public class {class_name}Test {{
    final String base = "https://{parsed.hostname}";
    JSONObject rules, pages;
    WebsiteAdapter adapter;
    final List<String> requested = new ArrayList<>();
    JSONObject resource(String name) throws Exception {{
        try (InputStream input = getClass().getResourceAsStream("/adapters/{parsed.hostname}/" + name)) {{
            if (input == null) throw new AssertionError("Missing synthetic fixture resource: " + name);
            return new JSONObject(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }}
    }}
    Document page(String url) throws Exception {{
        HttpUrl target = HttpUrl.get(url);
        if (!{class_name}.HOST.equals(target.host())) throw new AssertionError("Unexpected fixture host: " + target.host());
        String path = target.encodedPath(); requested.add(path);
        if (!pages.has(path)) throw new AssertionError("Unexpected fixture request: " + path);
        String text = pages.getString(path);
        return text.startsWith("{{") ? JsonRules.document(text) : Jsoup.parse(text, url);
    }}
    @Before public void setup() throws Exception {{
        rules = resource("fixture-source.json"); pages = resource("fixture-pages.json");
        adapter = new {class_name}(new Source(rules), this::page);
    }}
    @Test public void searchReturnsTypedBooks() throws Exception {{
        List<WebsiteAdapter.BookInfo> found = adapter.search("雨停");
        assertEquals(1, found.size()); assertEquals("雨停以后", found.get(0).name);
        assertEquals(base + "/book", found.get(0).url); assertEquals("作者甲", found.get(0).author);
    }}
    @Test public void detailsExtractNameAuthorIntroCoverAndLatestChapter() throws Exception {{
        WebsiteAdapter.BookInfo book = adapter.details(base + "/book");
        assertEquals("雨停以后", book.name); assertEquals("作者甲", book.author);
        assertEquals("树叶 & 海风", book.intro); assertEquals(base + "/cover.jpg", book.cover);
        assertEquals("第二章 灯塔", book.latestChapter); assertEquals(base + "/toc", book.tocUrl);
    }}
    @Test public void catalogKeepsChapterOrderAndDeduplicatesLinks() throws Exception {{
        pages.put("/toc", pages.getString("/toc") + "<div class='chapter'><a href='/chapter/1'>第一章 雨停</a></div>");
        List<WebsiteAdapter.Chapter> chapters = adapter.catalog(base + "/book");
        assertEquals(2, chapters.size()); assertEquals("第一章 雨停", chapters.get(0).title);
        assertEquals(base + "/chapter/2", chapters.get(1).url);
    }}
    @Test public void chapterRejectsErrorPagesAndNormalizesContent() throws Exception {{
        assertThrows(Source.Invalid.class, () -> adapter.chapter("第一章 雨停", base + "/denied"));
        String text = adapter.chapter("第一章 雨停", base + "/chapter/1");
        assertTrue(text.contains("树叶仍然滴着水。\\n远处传来脚步声")); assertFalse(text.contains("<p>"));
        assertTrue(requested.contains("/chapter/1_2"));
    }}
    @Test public void paginationRejectsCrossHostAndLoops() throws Exception {{
        pages.put("/chapter/1_2", "<article>远处传来脚步声，少年回头。</article><a class='next' href='https://other.example/part'>下一页</a>");
        assertThrows(Source.Invalid.class, () -> adapter.chapter("第一章", base + "/chapter/1"));
        pages.put("/chapter/1_2", "<article>远处传来脚步声，少年回头。</article><a class='next' href='/chapter/1'>下一页</a>");
        assertThrows(Source.Invalid.class, () -> adapter.chapter("第一章", base + "/chapter/1"));
    }}
    @Test public void jsonChapterPaginationUsesScalarUrls() throws Exception {{
        rules.getJSONObject("ruleContent").put("content", "$.body").put("nextContentUrl", "$.next");
        adapter = new {class_name}(new Source(rules), this::page);
        assertEquals("雨停以后，树叶还在滴水。\\n远处传来脚步声，少年回头。", adapter.chapter("第一章", base + "/json"));
    }}
    @Test public void utf8FixtureRetainsChineseAndHtmlEntities() throws Exception {{
        assertEquals("树叶 & 海风", adapter.details(base + "/book").intro);
        assertFalse(adapter.chapter("第二章 灯塔", base + "/chapter/2").contains("\\ufffd"));
    }}
}}
'''
    (out / f"{class_name}Test.java").write_text(test, encoding="utf-8")
    resources=out/"resources"/"adapters"/parsed.hostname
    resources.mkdir(parents=True,exist_ok=True)
    source,pages=fixture_data(parsed.hostname)
    for filename,data in (("fixture-source.json",source),("fixture-pages.json",pages)):
        (resources/filename).write_text(json.dumps(data,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
    readme = f'''# {source_name} 适配器

- 地址：`{base}`
- 域名：`{parsed.hostname}`
- 分类：`{category or '未分类'}`
- 适配器：`{class_name}`
- 状态：未测试、未启用
- 生成时间：`{datetime.now(timezone.utc).isoformat()}`

请先在 `adapter-config.json` 填写搜索、详情、目录、正文和分页规则，再使用现有 `Source` 校验规则。只有真实测试记录搜索、目录、正文均成功后，才可以把 `enabled` 和 `verified` 改为 `true`。

`{class_name}Test.java` 是可执行的合成夹具契约测试，使用注入的 `PageReader`，不会访问 `{parsed.hostname}`。它通过也不表示目标网站已适配。请将 Java 文件放入 Android 对应的 `full/java/io/qidu` 和 `full/test/io/qidu`，将 `resources/adapters` 复制到已配置的 `test/resources/adapters`，再运行指定测试类。也可在独立 JVM 测试任务中将 `resources` 加入 classpath。

合成素材位于 `resources/adapters/{parsed.hostname}`。实际适配时应另存授权网页快照、规则和真实测试报告；不要把合成规则作为目标网站规则导入。
'''
    (out / "README.md").write_text(readme, encoding="utf-8")
    return class_name

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("url", help="HTTPS 网站地址")
    parser.add_argument("--name", default="", help="网站名称，默认使用域名")
    parser.add_argument("--category", default="未分类")
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    parsed, base = parse_site(args.url)
    args.out.mkdir(parents=True, exist_ok=True)
    print(write(args.out, parsed, base, args.name, args.category))

if __name__ == "__main__":
    main()
