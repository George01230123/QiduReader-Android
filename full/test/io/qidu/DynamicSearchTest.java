// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import org.junit.Test;
import org.jsoup.Jsoup;
import org.json.*;
import static org.junit.Assert.*;

public class DynamicSearchTest {
    static final String HOME="https://sample.qidu.invalid/";
    static final String FORM="{{url=source.getKey();cookie.removeCookie(url);java.ajax(url).match(/form.*action=\"(.+?)\"/)[1]}}";
    static final String ITEM="<div class=book><a href='/b'>春雨</a></div>";
    static Source source(String request)throws Exception{return new Source(new JSONObject(Demo.json).put("searchUrl",request));}
    @Test public void trailingHeaderComma()throws Exception{
        String raw="{\"User-Agent\":\"Reader, test\",\"referer\":\"{{baseUrl}}\", \n}";
        assertEquals("Reader, test",LegadoSearchRequest.headers(raw,"sample.qidu.invalid").get("User-Agent"));
        assertThrows(Source.Invalid.class,()->LegadoSearchRequest.headers("{,}","sample.qidu.invalid"));
    }
    @Test public void jsSearchHeaders()throws Exception{
        assertEquals("Mozilla/5.0",LegadoSearchRequest.headers("Mozilla/5.0","sample.qidu.invalid").get("User-Agent"));
        assertEquals("Reader",LegadoSearchRequest.headers("@js:JSON.stringify({\"User-Agent\":\"Reader\"})","sample.qidu.invalid").get("User-Agent"));
        assertThrows(Source.Invalid.class,()->LegadoSearchRequest.headers("@js:JSON.stringify({\"Cookie\":\"bad\"})","sample.qidu.invalid"));
        assertThrows(Source.Invalid.class,()->LegadoSearchRequest.headers("Mozilla/x\nInjected: true","sample.qidu.invalid"));
    }
    @Test public void postScript()throws Exception{
        String script="@js:burl=source.getKey().match(/([^#]*)/)[1];url=burl+\"/search.html\";body=\"searchkey=\"+key;head={\"referer\":burl};$=java.post(url,body,head).headers();uri=$.Location||$.location;String(uri).replace('1.html','{{page}}.html');";
        Source s=source(script);
        assertEquals("a&b",s.searchRequest.form("a&b").value(0));
        assertEquals(HOME+"search.html",s.query("a&b"));
        assertThrows(Source.Invalid.class,()->source(script+"eval('x')"));
    }
    @Test public void numberedPages()throws Exception{
        assertEquals(HOME+"story_1.html",PageChapters.rows(1,HOME+"story.html",Jsoup.parse("<b>3</b>"),0).getJSONObject(1).getString("url"));
        assertEquals(HOME+"story_3.html",PageChapters.rows(2,HOME+"story.html",Jsoup.parse("<b>1</b>/<b>3</b>"),0).getJSONObject(2).getString("url"));
        assertThrows(Source.Invalid.class,()->PageChapters.rows(1,HOME+"story.html",Jsoup.parse("<b>3</b><b>4</b>"),0));
    }
    @Test public void publicHiddenFieldStaysInForm()throws Exception{
        Source s=source("@js:\n\nvar url=source.getKey();\n\nvar html = java.ajax(url);\n\ntoken = org.jsoup.Jsoup.parse(html).select('input[name=_token]').attr('value');\n\nurl+\"/search,\"+JSON.stringify({\n  \"body\": `_token=${token}&keyword=${key}&searchtype=articlename`,\n  \"method\": \"post\"\n})");
        LegadoWebsiteAdapter a=new LegadoWebsiteAdapter(s,u->Jsoup.parse("<form action='/search'><input type=hidden name=_token value='a&amp;b'></form>",HOME),(url,form)->{
            assertEquals(HOME+"search",url);assertEquals("a&b",form.value(0));assertEquals("春雨",form.value(1));return Jsoup.parse(ITEM);
        });
        assertEquals(1,a.search("春雨").size());
        assertThrows(Source.Invalid.class,()->new LegadoWebsiteAdapter(s,u->Jsoup.parse("<form action='/search'></form>",HOME)).search("book"));
    }
    @Test public void searchActionGet()throws Exception{
        Source s=source(FORM+"?searchkey={{key}}");
        assertTrue(s.searchRequest.dynamic.privateSession);
        LegadoWebsiteAdapter adapter=new LegadoWebsiteAdapter(s,url->{
            if(url.equals(HOME))return Jsoup.parse("<form action='/login'><input type=password></form><form action='search?mode=name'>",HOME+"root/");
            assertEquals(HOME+"root/search?mode=name&searchkey=a%26b",url);
            return Jsoup.parse(ITEM);
        });
        assertEquals("春雨",adapter.search("a&b").get(0).name);
    }
    @Test public void searchActionPost()throws Exception{
        Source s=source(FORM+",{\"method\":\"POST\",\"body\":\"searchkey={{key}}&offset={{(page-1)*15}}\"}");
        int[] calls={0};
        LegadoWebsiteAdapter adapter=new LegadoWebsiteAdapter(s,url->{
            calls[0]++;return Jsoup.parse("<form action='/find'><input name=q></form>",HOME);
        },(url,form)->{
            assertEquals(HOME+"find",url);assertEquals("雨&天",form.value(0));assertEquals("0",form.value(1));return Jsoup.parse(ITEM);
        });
        assertEquals(1,adapter.search("雨&天").size());assertEquals(1,calls[0]);
    }
    @Test public void rejectUntrustedOrAmbiguousLanding()throws Exception{
        for(String markup:new String[]{"<form action='//other.example/search'>","<form action='/a'></form><form action='/b'>","<form action='javascript:alert(1)'>","<form action='/login'><input type=password>"}){
            int[] calls={0};
            LegadoWebsiteAdapter adapter=new LegadoWebsiteAdapter(source(FORM+"?q={{key}}"),url->{calls[0]++;return Jsoup.parse(markup,HOME);});
            assertThrows(Source.Invalid.class,()->adapter.search("x"));assertEquals(1,calls[0]);
        }
        assertThrows(Source.Invalid.class,()->source("{{cookie.removeCookie(source.getKey());java.ajax('x')}}/s?q={{key}}"));
    }
    @Test public void redirectAndVariable()throws Exception{
        Source s=source("{{java.connect(source.getKey()).raw().request().url()}}find?q={{key}}");
        assertEquals(1,new LegadoWebsiteAdapter(s,url->{
            if(url.equals(HOME))return Jsoup.parse("",HOME+"m/");
            assertEquals(HOME+"m/find?q=abc",url);return Jsoup.parse(ITEM);
        }).search("abc").size());
        JSONObject raw=new JSONObject(Demo.json).put("ruleBookInfo",new JSONObject().put("init","@put:{t:\"text.目录@href\"}").put("tocUrl","@get:{t}"));
        assertEquals(1,new Source(raw).rows(HOME,true,true,u->Jsoup.parse(u.equals(HOME)?"<a href='/list'>目录</a>":"<a class=chapter href='/1'>起点</a>")).length());
    }
    @Test public void complexLink()throws Exception{
        String code="a@href@js:var id=result.match(/(\\d+).html\\/?$/)[1];var iid=parseInt(id/1000);'/book/'+iid+'/'+id+'/index.html';";
        assertEquals("/book/14/14321/index.html",new Source.Rule(code,"href").value(Jsoup.parse("<a href='14321.html'>title</a>"),true));
        assertEquals("",new Source.Rule(code,"href").value(Jsoup.parse("<a href='other'>title</a>"),true));
        assertEquals(HOME+"list/20",RuleExpression.address("@js:baseUrl.replace('/book','/list')").apply(HOME+"book/20"));
        assertThrows(Source.Invalid.class,()->new Source.Rule(code.replace("parseInt","eval"),"href"));
        assertThrows(Source.Invalid.class,()->new Source.Rule(code.replace("/book/","https://other.invalid/book/"),"href").expression.checkHost("sample.qidu.invalid"));
    }
    @Test public void orderedContentAndCatalog()throws Exception{
        JSONObject raw=new JSONObject(Demo.json);
        raw.getJSONObject("ruleToc").put("chapterList","+@js:org.jsoup.Jsoup.parse(result.replace(/\\.html/g,\"\")).select('.list li a').toArray().sort((a,b)=>a.attr('href')-b.attr('href')).map(x=>({n:x.text(),u:x.attr('href')+\".html\"}))").put("chapterName","n").put("chapterUrl","u");
        raw.getJSONObject("ruleContent").put("content","<js>java.getElements('@@id.txt@dd').toArray().sort((a,b)=>a.attr('data-id')-b.attr('data-id')).map(x=>x.html()).join('')</js>");
        Source s=new Source(raw);
        assertEquals(HOME+"2.html",s.rows(HOME,true,true,u->Jsoup.parse("<ul class=list><li><a href='10.html'>后</a><li><a href='2.html'>前</a>")).getJSONObject(0).getString("url"));
        assertEquals("甲\n乙",s.downloadText(HOME,u->Jsoup.parse("<dl id=txt><dd data-id=10>乙<dd data-id=2>甲</dl>")).trim());
        assertThrows(Source.Invalid.class,()->s.downloadText(HOME,u->Jsoup.parse("<dl id=txt><dd data-id=2>乙<dd data-id=2>甲</dl>")));
    }
}
