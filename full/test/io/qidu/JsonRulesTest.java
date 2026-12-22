package io.qidu;

import org.junit.Test;
import org.json.*;
import static org.junit.Assert.*;

public class JsonRulesTest {
    @Test public void jsonSearchCatalogAndChapterUseIndependentPaths()throws Exception{
        JSONObject rule=new JSONObject(Demo.json);
        rule.put("ruleSearch",new JSONObject().put("bookList","$.data.books[*]").put("name","$.name").put("bookUrl","$.url"));
        rule.put("ruleToc",new JSONObject().put("chapterList","$.chapters[*]").put("chapterName","$.title").put("chapterUrl","$.url"));
        rule.put("ruleContent",new JSONObject().put("content","$.data.content"));
        Source s=new Source(rule);
        JSONArray hits=s.rows("https://sample.qidu.invalid/search",false,false,u->JsonRules.document("{\"data\":{\"books\":[{\"name\":\"雨停\",\"url\":\"/book\"}]}}"));
        assertEquals("雨停",hits.getJSONObject(0).getString("name"));
        JSONArray toc=s.rows("https://sample.qidu.invalid/book",true,false,u->JsonRules.document("{\"chapters\":[{\"title\":\"第一章\",\"url\":\"/1\"}]}"));
        assertEquals("https://sample.qidu.invalid/1",toc.getJSONObject(0).getString("url"));
        String body=s.downloadText("https://sample.qidu.invalid/1",u->JsonRules.document("{\"data\":{\"content\":\"雨停以后，街边的树叶还在滴水。\\n远处传来了脚步声。\"}}"));
        assertTrue(body.contains("街边的树叶"));assertFalse(body.contains("{\""));
    }
    @Test public void unsupportedExecutableAndRecursiveJsonPathsAreRejected(){
        for(String path:new String[]{"$..name","$.books[?(@.x)]","$.books[999999999999]","$.x()","$.books[*].x[*].y[*]"})
            assertThrows(Source.Invalid.class,()->new Source.Rule(path,"text"));
    }
    @Test public void invalidJsonIsNotReportedAsDnsOrNetworkError(){
        assertTrue(assertThrows(Source.Invalid.class,()->JsonRules.document("{\"books\":[}")).getMessage().contains("JSON"));
    }
}
