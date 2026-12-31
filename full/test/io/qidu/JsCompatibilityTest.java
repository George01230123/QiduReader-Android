// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import org.junit.Test;
import org.jsoup.Jsoup;
import org.json.*;
import static org.junit.Assert.*;

public class JsCompatibilityTest {
    @Test public void capturesAndStrings()throws Exception{
        Source.Rule r=new Source.Rule("@onclick@js:result.match(/\\('(.*?)', '', ''\\)/)[1]","href");
        assertEquals("/a",r.value(Jsoup.parse("<a onclick=\"read('/a', '', '')\">A</a>").selectFirst("a"),true));
        assertEquals("",r.value(Jsoup.parse("<a onclick='unknown'>A</a>").selectFirst("a"),true));
        assertEquals("第13章",new Source.Rule("p@text<js>result.replace(/^(\\d+).*/,'第$1章')</js>","text").value(Jsoup.parse("<p>13. abc"),false));
        assertEquals("/book/13.html",new Source.Rule("p@text@js:'/book/'+String(result).trim()+'.html'","href").value(Jsoup.parse("<p>13"),true));
        assertEquals("雨",new Source.Rule("p@text@js:result.replace(/甲/g,'').replace('乙','')","text").value(Jsoup.parse("<p>甲乙雨甲"),false));
    }
    @Test public void regexGroupLinks()throws Exception{
        assertEquals("/book/21",new Source.Rule("a@href##reader/(\\d+)-(\\d+)##book/$1","href")
            .value(Jsoup.parse("<a href='/reader/21-55'>abc</a>"),true));
        assertEquals("/21",new Source.Rule("##data-link=\"([^\"]+)\"##$1###","href")
            .value(Jsoup.parse("<a data-link='/21'>abc</a>"),true));
    }
    @Test public void rejectsHostCallsAndInvalidCaptures()throws Exception{
        for(String code:new String[]{"java.ajax(result)","result.trim();java.get('secret')","eval(result)","result.match(/abc/)[1]","result.replace(/(a)/,'$2')","result.replace(/a*/g,'x')","result+',{webView:true}'"})
            assertThrows(Source.Invalid.class,()->new Source.Rule("a@href@js:"+code,"href"));
        assertThrows(Source.Invalid.class,()->new Source(new JSONObject(Demo.json).put("searchUrl","/s?k={{key}},{\"method\":\"GET\"}\n@js:java.ajax(result)")));
    }
    @Test public void legacyFirstSearchPage()throws Exception{
        Source source=new Source(new JSONObject(Demo.json).put("searchUrl","/s?q={{encodeURIComponent(key)}}&page={{page-1}},<\"charset\":\"utf-8\">"));
        assertTrue(source.query("a&b").endsWith("/s?q=a%26b&page=0"));
    }
    @Test public void formRedirectToPageZero()throws Exception{
        String script="so=String(result).replace(\"{{key}}\",key);var url=java.connect(so).raw().request().url();String(url).replace(/result.*searchid/,\"result/index.php?page={{page-1}}&searchid\");";
        okhttp3.HttpUrl origin=okhttp3.HttpUrl.get("https://sample.qidu.invalid/");
        LegadoSearchRequest request=new LegadoSearchRequest(origin,"/search,{\"method\":\"POST\",\"body\":\"q={{key}}\"}\n@js:"+script);
        assertEquals("/result/index.php",request.firstPage(origin.resolve("/result/x?searchid=5")).encodedPath());
        assertEquals("0",request.firstPage(origin.resolve("/result/x?searchid=5")).queryParameter("page"));
        assertEquals("2",request.firstPage(origin.resolve("/result/x?searchid=5&page=2")).queryParameter("page"));
    }
    @Test public void staticNextPageWithBrowserHint()throws Exception{
        JSONObject raw=new JSONObject(Demo.json);
        raw.getJSONObject("ruleContent").put("nextContentUrl","text.下一页@href##$##,{'webView': true}");
        String text=new Source(raw).downloadText("https://sample.qidu.invalid/1",url->Jsoup.parse(url.endsWith("/1")?"<article><p>起点</p></article><a href='/2'>下一页</a>":"<article><p>终点</p></article>"));
        assertEquals("起点\n终点",text.trim());
    }
    @Test public void orderedJsPages()throws Exception{
        JSONObject raw=new JSONObject(Demo.json);
        raw.getJSONObject("ruleToc").put("nextTocUrl","@js:if(result.match(/\\/(\\d+)页/)){var n=result.match(/\\/(\\d+)页/)[1];baseUrl=baseUrl.replace(/(.+)\\//,'$1');var list=[];for(var i=2;i<=n;i++){list.push(baseUrl+\"_\"+i+\"/\");}list}");
        Source source=new Source(raw);String start="https://sample.qidu.invalid/list/";
        JSONArray rows=source.rows(start,true,true,u->Jsoup.parse("<div>1/3页</div><a class=chapter href='"+u+"item'>章节"+u.length()+"</a>"));
        assertEquals("https://sample.qidu.invalid/list_3/item",rows.getJSONObject(2).getString("url"));
        assertThrows(Source.Invalid.class,()->source.rows(start,true,true,u->Jsoup.parse("1/101页<a class=chapter href='/item'>章节</a>")));
    }
}
