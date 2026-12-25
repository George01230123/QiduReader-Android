package io.qidu;

import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class JsonPaginationTest {
    @Test public void commonLegadoTagChainsAndIndexesParseWithoutScriptExecution()throws Exception{
        Source.Rule rule=new Source.Rule("class.con.0@tag.p@text", "text");
        org.jsoup.nodes.Document doc=org.jsoup.Jsoup.parse("<div class='con' id='booktxt'><p>第一段</p><p>第二段</p></div><div class='con'><p>错误来源</p></div>");
        assertEquals(2,rule.all(doc).size());assertEquals("第一段",rule.all(doc).get(0).text());assertEquals("第二段",rule.all(doc).get(1).text());
        Source.Rule indexed=new Source.Rule("id.booktxt.0@tag.p.1@text", "text");
        assertEquals("第二段",indexed.value(doc,false));
    }
    Source source()throws Exception{
        JSONObject raw=new JSONObject(Demo.json);
        raw.put("ruleToc",new JSONObject().put("chapterList","$.chapters[*]").put("chapterName","$.title").put("chapterUrl","$.url").put("nextTocUrl","$.next"));
        raw.put("ruleContent",new JSONObject().put("content","$.body").put("nextContentUrl","$.next"));
        return new Source(raw);
    }
    @Test public void jsonCatalogFollowsScalarNextUrl()throws Exception{
        JSONArray rows=source().rows("https://sample.qidu.invalid/toc",true,true,url->JsonRules.document(url.endsWith("/toc")?
            "{\"chapters\":[{\"title\":\"第一章 雨停\",\"url\":\"/1\"}],\"next\":\"/toc2\"}":
            "{\"chapters\":[{\"title\":\"第二章 远行\",\"url\":\"/2\"}],\"next\":null}"));
        assertEquals(2,rows.length());
    }
    @Test public void jsonChapterFollowsScalarNextUrlAndSeparatesParagraphs()throws Exception{
        String body=source().downloadText("https://sample.qidu.invalid/1",url->JsonRules.document(url.endsWith("/1")?
            "{\"body\":\"雨停以后，树叶还在滴水。\",\"next\":\"/1_2\"}":
            "{\"body\":\"远处传来脚步声，少年回头。\"}"));
        assertEquals("雨停以后，树叶还在滴水。\n远处传来脚步声，少年回头。",body);
    }
    @Test public void jsonPaginationRejectsCrossHostAndLoops()throws Exception{
        assertThrows(Source.Invalid.class,()->source().downloadText("https://sample.qidu.invalid/1",url->JsonRules.document("{\"body\":\"雨停以后，树叶还在滴水。\",\"next\":\"https://other.example/2\"}")));
        assertThrows(Source.Invalid.class,()->source().downloadText("https://sample.qidu.invalid/1",url->JsonRules.document("{\"body\":\"雨停以后，树叶还在滴水。\",\"next\":\"/1\"}")));
    }
}
