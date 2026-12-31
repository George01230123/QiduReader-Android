// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import org.junit.Test;
import org.jsoup.Jsoup;
import org.json.*;
import static org.junit.Assert.*;

public class ApiReaderTest {
    private static final String HOME="https://sample.qidu.invalid/";
    @Test public void recurringPreviewAcrossPages()throws Exception{
        Source s=new Source(new JSONObject(Demo.json));
        String preview="<dl><dt>最新8章节(倒叙)<dd><a class=chapter href=/b>第二章</a><dt>正文<dd>";
        JSONArray rows=s.rows(HOME,true,true,url->Jsoup.parse(preview+(url.equals(HOME)
            ?"<a class=chapter href=/a>第一章</a></dl><a rel=next href=/2>下一页</a>"
            :"<a class=chapter href=/b>第二章</a></dl>")));
        assertEquals(2,rows.length());assertEquals("第一章",rows.getJSONObject(0).getString("name"));
        assertThrows(Source.Invalid.class,()->s.rows(HOME,true,true,url->Jsoup.parse(preview+(url.equals(HOME)
            ?"<a class=chapter href=/a>第一章</a></dl><a rel=next href=/2>下一页</a>"
            :"<a class=chapter href=/c>第三章</a></dl>"))));
    }
    @Test public void clientPagerRequiresEndEvidence()throws Exception{
        Source s=new Source(new JSONObject(Demo.json));
        String pager="<a href='javascript:;' onclick='next()'>下一页</a>";
        assertTrue(s.downloadText(HOME,u->Jsoup.parse("<article><p>正文（本章完）</p></article>"+pager)).contains("正文"));
        assertThrows(Source.Invalid.class,()->s.downloadText(HOME,u->Jsoup.parse("<article><p>未结束</p></article>"+pager)));
    }
    @Test public void jsonCatalogAndParagraphs()throws Exception{
        JSONObject raw=new JSONObject(Demo.json);
        raw.put("ruleToc",new JSONObject().put("chapterList","$..book.chapters[*]").put("chapterName","$.title").put("chapterUrl","/read/{$..id}"));
        raw.getJSONObject("ruleContent").put("content","$.data.paragraphs[*].text");
        Source s=new Source(raw);
        JSONArray rows=s.rows(HOME,true,true,u->JsonRules.document("{\"payload\":{\"book\":{\"chapters\":[{\"title\":\"雨\",\"meta\":{\"id\":42}}]}}}"));
        assertEquals(HOME+"read/42",rows.getJSONObject(0).getString("url"));
        assertEquals("开头\n结尾",s.downloadText(HOME,u->JsonRules.document("{\"data\":{\"paragraphs\":[{\"text\":\"开头\"},{\"text\":\"结尾\"}]}}")).trim());
        raw.getJSONObject("ruleContent").put("content","$..chapterContent");
        Source nested=new Source(raw);
        assertEquals("正文",nested.downloadText(HOME,u->JsonRules.document("{\"data\":{\"chapterContent\":\"正文\"}}")).trim());
        assertThrows(Source.Invalid.class,()->nested.downloadText(HOME,u->JsonRules.document("[{\"chapterContent\":\"甲\"},{\"chapterContent\":\"乙\"}]")));
        raw.getJSONObject("ruleToc").put("chapterUrl","https://other.invalid/read/{$.id}");
        assertThrows(Source.Invalid.class,()->new Source(raw));
    }
    @Test public void titlePipeline()throws Exception{
        Source.Rule title=new Source.Rule("a@text@js:result.replace(/第([零一二两三四五六七八九十百千]+)章/g,java.toNumChapter(result))\n##(章)([^ ]+)##$1 $2","text");
        assertEquals("第23章 归途",title.value(Jsoup.parse("<a>第二十三章归途</a>"),false));
    }
}
