// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.io.*;
import org.json.*;
import org.jsoup.Jsoup;
import org.junit.Test;
import static org.junit.Assert.*;

public class UnifiedSourceTest {
    @Test public void oldFlatRulesSurviveImportAndReadAnEntireBook()throws Exception{
        JSONObject rule=new JSONObject().put("bookSourceName","旧版静态规则").put("bookSourceUrl","http://example.org:80/")
            .put("ruleSearchUrl","/find?q=searchKey&page=searchPage").put("ruleSearchList",".absent||class.hit")
            .put("ruleSearchName","h3@text||a@text##《|》|_.*").put("ruleSearchNoteUrl","/a/@href")
            .put("ruleChapterList","id.toc@tag.li!0:2@a").put("ruleChapterName","text").put("ruleContentUrl","href")
            .put("ruleBookContent","#empty@text||//*[@id='body']/text()##广告[0-9]+");
        RuleStream.Result result=RuleStream.read(new ByteArrayInputStream(new JSONArray().put(rule).toString().getBytes("UTF-8")));
        assertEquals(1,result.good.size());
        Source source=new Source(new JSONObject(result.good.values().iterator().next().raw));
        assertEquals("https://example.org/find?q=abc&page=1",source.query("abc"));
        WebsiteAdapter adapter=new LegadoWebsiteAdapter(source,url->{
            if(url.contains("/find?"))return Jsoup.parse("<div class=hit><h3></h3><a href='http://example.org/book'>《晨光》_最新章节</a></div>");
            if(url.endsWith("/book"))return Jsoup.parse("<ul id=toc><li>前言<li><a href='/1'>第一章 晨光</a><li>尾注</ul>");
            return Jsoup.parse("<p id=empty></p><article id=body>广告123"+"清晨的风吹过树梢。".repeat(80)+"</article>");
        });
        WebsiteAdapter.BookInfo b=adapter.search("晨光").get(0);
        assertEquals("晨光",b.name);
        assertEquals("https://example.org/book",b.url);
        WebsiteAdapter.Chapter c=adapter.catalog(b.url).get(0);
        assertEquals("第一章 晨光",c.title);
        assertEquals("https://example.org/1",c.url);
        assertEquals("清晨的风吹过树梢。".repeat(80),adapter.chapter(c.title,c.url));
    }
    @Test public void jsonArrayAndStringEncodedRules()throws Exception{
        JSONObject raw=new JSONObject(Demo.json);
        raw.put("ruleSearch",new JSONObject().put("bookList","@json:$.hits")
            .put("name","$['title']").put("bookUrl","{{$.link}}").toString());
        Source s=new Source(raw);
        JSONArray rows=s.rows(s.query("a"),false,false,u->JsonRules.document("{\"hits\":[{\"title\":\"雨\",\"link\":\"/book\"}]}"));
        assertEquals("雨",rows.getJSONObject(0).getString("name"));
    }
    @Test public void replacementAndPagingAttribute()throws Exception{
        assertEquals("海风",new Source.Rule("p@text##海浪##海风","text").value(Jsoup.parse("<p>海浪</p>"),false));
        JSONObject raw=new JSONObject(Demo.json);
        raw.getJSONObject("ruleContent").put("content","p@textNode").put("nextContentUrl","option@value||a.next@href");
        String text=new Source(raw).downloadText("https://sample.qidu.invalid/1",
            u->Jsoup.parse(u.endsWith("/1")?"<p>起点</p><option value='/2'>下一页</option>":"<p>终点</p>"));
        assertEquals("起点\n终点",text.trim());
    }
    @Test public void neverRunsScriptsOrFallsBackToCleartext()throws Exception{
        Source s=new Source(new JSONObject(Demo.json));
        for(String link:new String[]{"http://other.example/x","http://sample.qidu.invalid:9000/x","http://user@sample.qidu.invalid/foo"})
            assertThrows(Source.Invalid.class,()->s.resolve(s.query("abc"),link));
        for(String rule:new String[]{"p@text||@js:result","p@text##(a+)+","p@text##$##,{'webView':true}","p@text##.*"})
            assertThrows(Source.Invalid.class,()->new Source.Rule(rule,"text"));
    }

    @Test public void nestedResultsWithTemplate()throws Exception{
        Source source=new Source(new JSONObject(Demo.json).put("ruleSearch",new JSONObject()
            .put("bookList","$..search[*]").put("name","$.title").put("bookUrl","/book/{{$.id}}")));
        JSONArray rows=source.rows(source.query("a"),false,false,u->JsonRules.document("{\"data\":{\"search\":[{\"title\":\"雨\",\"id\":42}]}}"));
        assertEquals("https://sample.qidu.invalid/book/42",rows.getJSONObject(0).getString("url"));
    }
    @Test public void xpathVolumeBoundary()throws Exception{
        assertEquals(1,new Source.Rule("//*[@id='list']//dt[2]/following-sibling::dd/a","").all(
            Jsoup.parse("<dl id=list><dt>最新</dt><dd><a>前</a></dd><dt>全部</dt><dd><a>后</a></dd></dl>")).size());
    }
    @Test public void orderedCatalogOptions()throws Exception{
        JSONObject raw=new JSONObject(Demo.json);
        raw.getJSONObject("ruleToc").put("nextTocUrl","//select/option[not(@selected)]/@value");
        JSONArray rows=new Source(raw).rows("https://sample.qidu.invalid/1",true,true,url->{
            String html="<select>";
            for(int i=1;i<=3;i++)html+="<option value='/"+i+"'"+(url.endsWith("/"+i)?" selected":"")+">"+i+"</option>";
            return Jsoup.parse(html+"</select><a class=chapter href='"+url+"x'>章节"+url.substring(url.length()-1)+"</a>");
        });
        assertEquals(3,rows.length());
    }
    @Test public void standaloneStory()throws Exception{
        JSONObject raw=new JSONObject(Demo.json);
        raw.getJSONObject("ruleToc").put("chapterList","h1").remove("chapterUrl");
        String url="https://sample.qidu.invalid/book";
        assertEquals(url,new Source(raw).rows(url,true,true,u->Jsoup.parse("<h1>晨光</h1><article><p>"+"清晨的风吹过树梢。".repeat(80)+"</p></article>")).getJSONObject(0).getString("url"));
    }
}
