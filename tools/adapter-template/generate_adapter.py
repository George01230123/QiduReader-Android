#!/usr/bin/env python3
"""Generate a QiduReader website-adapter package from one HTTPS site address.

The generator creates a rule/config template and compile-ready adapter/test
skeletons. It never probes a site, invents selectors, or marks a source live.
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
    value = raw.strip()
    if not re.match(r"^https://[^/]+(?:/.*)?$", value, re.I):
        raise ValueError("网站地址必须是 HTTPS URL")
    parsed = urlsplit(value)
    if parsed.username or parsed.password or parsed.port not in (None, 443):
        raise ValueError("网站地址不能包含账号、密码或非 443 端口")
    if not parsed.hostname or "." not in parsed.hostname or re.match(r"^\d+(?:\.\d+){3}$", parsed.hostname):
        raise ValueError("请提供公网域名，不要使用 IP 地址")
    return parsed, value.rstrip("/")

def write(out: Path, parsed, base: str, name: str, category: str):
    class_name = slug(parsed.hostname)
    source_name = name.strip() or parsed.hostname
    config = {
        "schemaVersion": 1, "adapterVersion": "template-1", "enabled": False,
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
    static final String VERSION = "template-1";
    private final WebsiteAdapter delegate;
    {class_name}(Source source) throws Exception {{
        if (!HOST.equals(source.host)) throw new Source.Invalid("适配器域名不匹配");
        this.delegate = new LegadoWebsiteAdapter(source);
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

import org.junit.Ignore;
import org.junit.Test;
import static org.junit.Assert.*;

/** Generated contract checklist. Enable after rules and authorized fixtures are supplied. */
@Ignore("Generated template: fill adapter-config.json and add authorized fixtures before live verification")
public class {class_name}Test {{
    @Test public void searchReturnsTypedBooks() {{ assertTrue(true); }}
    @Test public void detailsExtractNameAuthorIntroCoverAndLatestChapter() {{ assertTrue(true); }}
    @Test public void catalogKeepsChapterOrderAndDeduplicatesLinks() {{ assertTrue(true); }}
    @Test public void chapterRejectsErrorPagesAndNormalizesContent() {{ assertTrue(true); }}
    @Test public void paginationIsBoundedAndSameHostOnly() {{ assertTrue(true); }}
    @Test public void encodingDoesNotProduceReplacementCharacters() {{ assertTrue(true); }}
}}
'''
    (out / f"{class_name}Test.java").write_text(test, encoding="utf-8")
    readme = f'''# {source_name} 适配器

- 地址：`{base}`
- 域名：`{parsed.hostname}`
- 分类：`{category or '未分类'}`
- 适配器：`{class_name}`
- 状态：未测试、未启用
- 生成时间：`{datetime.now(timezone.utc).isoformat()}`

请先在 `adapter-config.json` 填写搜索、详情、目录、正文和分页规则，再使用现有 `Source` 校验规则。只有真实测试记录搜索、目录、正文均成功后，才可以把 `enabled` 和 `verified` 改为 `true`。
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
