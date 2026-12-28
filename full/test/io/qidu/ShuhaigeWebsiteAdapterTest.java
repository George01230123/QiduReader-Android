package io.qidu;
import java.util.*;
import org.json.*;
import org.jsoup.Jsoup;
import org.junit.Test;
import static org.junit.Assert.*;

public class ShuhaigeWebsiteAdapterTest {
    @Test public void searchVisitsHomeThenSubmitsKeywordWithoutOpeningAnyBook()throws Exception{
        List<String> requests=new ArrayList<>();Source source=ShuhaigeWebsiteAdapter.source();
        WebsiteAdapter adapter=new ShuhaigeWebsiteAdapter(source,url->{
            assertEquals("https://www.shuhaige.net/",url);requests.add("home");return Jsoup.parse("<title>书库</title>",url);
        },(url,form)->{
            assertEquals(List.of("home"),requests);assertEquals("https://www.shuhaige.net/search.html",url);
            assertEquals("searchtype",form.name(0));assertEquals("all",form.value(0));assertEquals("测试 & 新书",form.value(1));requests.add("post");
            return Jsoup.parse("<div id=sitembox><dl><dd><h3><a href='/42/'>测试书</a></h3></dd><dd class=book_other><span>作者甲</span></dd></dl></div>",url);
        });
        List<WebsiteAdapter.BookInfo> books=adapter.search(" 测试 & 新书 ");
        assertEquals(List.of("home","post"),requests);assertEquals(1,books.size());assertEquals("测试书",books.get(0).name);
        assertEquals("https://www.shuhaige.net/42/",books.get(0).url);assertEquals("作者甲",books.get(0).author);
    }
    @Test public void catalogAndBodyReuseExistingParserWithoutRunningSearch()throws Exception{
        Source source=ShuhaigeWebsiteAdapter.source();WebsiteAdapter adapter=new ShuhaigeWebsiteAdapter(source,url->{
            if(url.endsWith("/42/"))return Jsoup.parse("<div id=list><dd><a href='/42/1.html'>第一章 雨停</a></dd><dd><a href='/42/2.html'>第二章 灯塔</a></dd></div>",url);
            return Jsoup.parse("<div id=content>雨停以后，街边的树叶仍然滴着水。<br>远处传来了脚步声，少年抬起头，看见灯塔的光。</div>",url);
        },(url,form)->{throw new AssertionError("must not submit a search");});
        assertEquals(2,adapter.catalog("https://www.shuhaige.net/42/").size());
        assertTrue(adapter.chapter("第一章 雨停","https://www.shuhaige.net/42/1.html").contains("灯塔的光"));
    }
    @Test public void invalidKeywordNeverContactsWebsite()throws Exception{
        WebsiteAdapter adapter=new ShuhaigeWebsiteAdapter(ShuhaigeWebsiteAdapter.source(),url->{throw new AssertionError("no GET");},(url,form)->{throw new AssertionError("no POST");});
        assertThrows(Source.Invalid.class,()->adapter.search(" "));
        assertThrows(Source.Invalid.class,()->adapter.search("字".repeat(81)));
    }
    @Test public void adapterMarkerCannotEnableOtherHosts()throws Exception{
        JSONObject raw=new JSONObject(ShuhaigeWebsiteAdapter.source().raw).put("bookSourceUrl","https://other.example.org").put("searchUrl","/search?q={{key}}");
        assertThrows(Source.Invalid.class,()->new ShuhaigeWebsiteAdapter(new Source(raw)));
    }
    @Test public void latestChapterPreviewCannotReorderFullCatalog()throws Exception{
        WebsiteAdapter adapter=new ShuhaigeWebsiteAdapter(ShuhaigeWebsiteAdapter.source(),url->Jsoup.parse(
            "<div id=list><dl><dt>最新章节</dt><dd><a href='/42/2.html'>第二章 灯塔</a></dd>"
            +"<dt>正文</dt><dd><a href='/42/1.html'>第一章 雨停</a></dd><dd><a href='/42/2.html'>第二章 灯塔</a></dd></dl></div>",url),
            (url,form)->{throw new AssertionError("no search");});
        List<WebsiteAdapter.Chapter> chapters=adapter.catalog("https://www.shuhaige.net/42/");
        assertEquals(2,chapters.size());assertEquals("第一章 雨停",chapters.get(0).title);assertEquals("第二章 灯塔",chapters.get(1).title);
    }
    @Test public void latestOnlyPageIsNeverAcceptedAsFullCatalog()throws Exception{
        WebsiteAdapter adapter=new ShuhaigeWebsiteAdapter(ShuhaigeWebsiteAdapter.source(),url->Jsoup.parse(
            "<div id=list><dl><dt>最新章节</dt><dd><a href='/42/2.html'>第二章 灯塔</a></dd></dl></div>",url),
            (url,form)->{throw new AssertionError("no search");});
        assertThrows(Source.Invalid.class,()->adapter.catalog("https://www.shuhaige.net/42/"));
    }
    @Test public void persistedNativeSourceIsCreatedThroughBothProductionFactories()throws Exception{
        Source saved=new Source(new JSONObject(ShuhaigeWebsiteAdapter.source().raw));
        assertTrue(Library.createAdapter(saved) instanceof ShuhaigeWebsiteAdapter);
        assertTrue(new AdapterRegistry(List.of(saved)).get(saved.id) instanceof ShuhaigeWebsiteAdapter);
    }
}
