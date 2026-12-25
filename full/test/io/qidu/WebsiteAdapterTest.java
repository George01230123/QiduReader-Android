// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.util.*;
import org.json.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.Test;
import static org.junit.Assert.*;

/** Local, synthetic fixtures: these tests make no claim about a live website. */
public class WebsiteAdapterTest {
    JSONObject rules()throws Exception{
        return new JSONObject(Demo.json).put("ruleBookInfo",new JSONObject()
            .put("name","h1@text").put("author",".author@text").put("intro",".intro@text")
            .put("coverUrl","img.cover@src").put("lastChapter",".latest@text"));
    }
    @Test public void adapterReturnsTypedDetailsAndRejectsCrossHostCover()throws Exception{
        Source source=new Source(rules());
        WebsiteAdapter adapter=new LegadoWebsiteAdapter(source,url->Jsoup.parse("<h1> 雨停以后 </h1><span class=author>作者甲</span>"
            +"<div class=intro>树叶 &amp; 海风</div><span class=latest>第三章 归来</span><img class=cover src='https://other.example/cover.jpg'>",url));
        WebsiteAdapter.BookInfo book=adapter.details("https://sample.qidu.invalid/book");
        assertEquals("雨停以后",book.name);assertEquals("作者甲",book.author);assertEquals("树叶 & 海风",book.intro);
        assertEquals("第三章 归来",book.latestChapter);assertEquals("",book.cover);
        assertEquals(source.id,book.sourceId);assertEquals("https://sample.qidu.invalid/book",book.url);
    }
    @Test public void chapterAdapterUsesAllPagesAndValidatesContent()throws Exception{
        JSONObject raw=rules();raw.getJSONObject("ruleContent").put("content","#content@text").put("nextContentUrl","a.next@href");
        Source source=new Source(raw);List<String> requested=new ArrayList<>();
        WebsiteAdapter adapter=new LegadoWebsiteAdapter(source,url->{requested.add(url);return Jsoup.parse(url.endsWith("/1")?
            "<div id=content>雨停以后，街边的树叶仍然滴着水。</div><a class=next href='/1_2'>下一页</a>":
            "<div id=content>远处传来了脚步声，少年抬起头，看见灯塔的光。</div>",url);});
        String text=adapter.chapter("第一章 雨停", "https://sample.qidu.invalid/1");
        assertTrue(text.contains("街边的树叶"));assertTrue(text.contains("灯塔的光"));
        assertEquals(Arrays.asList("https://sample.qidu.invalid/1","https://sample.qidu.invalid/1_2"),requested);
    }
    @Test public void adapterIsolationKeepsSameHostRulesSeparate()throws Exception{
        Source a=new Source(rules()),b=new Source(rules().put("bookSourceName","第二套规则"));
        AdapterRegistry registry=new AdapterRegistry(Arrays.asList(a,b));
        assertEquals(2,registry.all().size());assertNotSame(registry.get(a.id),registry.get(b.id));
        assertEquals(a.id,registry.get(a.id).info().id);assertEquals(b.id,registry.get(b.id).info().id);
        assertThrows(Source.Invalid.class,()->registry.get("missing"));
    }
    @Test public void missingBodyCannotBecomeSuccessfulChapter()throws Exception{
        WebsiteAdapter adapter=new LegadoWebsiteAdapter(new Source(rules()),url->Jsoup.parse("<h1>Access denied</h1>",url));
        assertThrows(Source.Invalid.class,()->adapter.chapter("第一章", "https://sample.qidu.invalid/1"));
    }
    @Test public void unsupportedDetailsFailBeforeMakingARequest()throws Exception{
        int[] requests={0};
        WebsiteAdapter adapter=new LegadoWebsiteAdapter(new Source(new JSONObject(Demo.json)),url->{requests[0]++;throw new java.io.IOException("offline");});
        assertThrows(Source.Invalid.class,()->adapter.details("https://sample.qidu.invalid/book"));
        assertEquals(0,requests[0]);
    }
    @Test public void jsonDetailsExtractMetadataAndToc()throws Exception{
        JSONObject raw=rules();raw.put("ruleBookInfo",new JSONObject().put("name","$.name").put("author","$.author")
            .put("intro","$.intro").put("coverUrl","$.cover").put("lastChapter","$.latest").put("tocUrl","$.toc"));
        WebsiteAdapter adapter=new LegadoWebsiteAdapter(new Source(raw),url->JsonRules.document(
            "{\"name\":\" 雨停以后 \",\"author\":\"林海\",\"intro\":\"灯塔边的故事\",\"cover\":\"/cover.jpg\",\"latest\":\"第三章\",\"toc\":\"/toc\"}"));
        WebsiteAdapter.BookInfo book=adapter.details("https://sample.qidu.invalid/book");
        assertEquals("雨停以后",book.name);assertEquals("林海",book.author);
        assertEquals("灯塔边的故事",book.intro);assertEquals("第三章",book.latestChapter);
        assertEquals("https://sample.qidu.invalid/toc",book.tocUrl);
    }
}
