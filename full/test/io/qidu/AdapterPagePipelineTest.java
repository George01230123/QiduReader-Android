package io.qidu;

import java.util.*;
import okhttp3.HttpUrl;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

/** Replace only the network fetch; run the default adapter and actual page sanitization. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,shadows=AdapterPagePipelineTest.Pages.class, instrumentedPackages={"io.qidu"})
public class AdapterPagePipelineTest {
    @Implements(value=Source.class,isInAndroidSdk=false)
    public static class Pages {
        static final Map<String,String> html=new HashMap<>();
        @Implementation protected static String fetch(HttpUrl url,int max)throws java.io.IOException {
            String page=html.get(url.encodedPath());
            if(page==null)throw new java.io.IOException("Unexpected fixture request: "+url.encodedPath());
            return page;
        }
    }
    @Before public void setup(){Pages.html.clear();}
    Source source()throws Exception {
        JSONObject raw=new JSONObject(Demo.json).put("bookSourceUrl","https://pages.example.org/")
            .put("searchUrl","/search?q={{key}}");
        raw.getJSONObject("ruleToc").put("nextTocUrl","nav a.next@href");
        raw.getJSONObject("ruleContent").put("nextContentUrl","nav a.next@href");
        return new Source(raw);
    }
    @Test public void defaultAdapterKeepsCatalogNavigationUntilPaginationIsRead()throws Exception {
        Pages.html.put("/book","<a class=chapter href='/1'>第一章 雨停</a><nav><a class=next href='/toc2'>下一页</a></nav>");
        Pages.html.put("/toc2","<a class=chapter href='/2'>第二章 灯塔</a>");
        List<WebsiteAdapter.Chapter> chapters=new LegadoWebsiteAdapter(source()).catalog("https://pages.example.org/book");
        assertEquals(2,chapters.size());assertEquals("第二章 灯塔",chapters.get(1).title);
    }
    @Test public void defaultAdapterReadsBodyPagesBeforeRemovingNavigation()throws Exception {
        Pages.html.put("/1","<article><p>雨停以后，街边的树叶仍然滴着水。</p></article><nav><a class=next href='/1_2'>下一页</a><span>不应混入正文的导航</span></nav>");
        Pages.html.put("/1_2","<article><p>远处传来了脚步声，少年抬起头，看见灯塔的光。</p></article>");
        String text=new LegadoWebsiteAdapter(source()).chapter("第一章 雨停","https://pages.example.org/1");
        assertTrue(text,text.contains("灯塔的光"));assertFalse(text.contains("不应混入正文"));
    }
    @Test public void parkedDomainIsReportedAsAnUnavailableSource()throws Exception {
        Pages.html.put("/search","<title>pages.example.org</title><p>域名 [pages.example.org] 正在出售中</p>");
        Source.Invalid error=assertThrows(Source.Invalid.class,()->new LegadoWebsiteAdapter(source()).search("蛊真人"));
        assertTrue(error.getMessage(),error.getMessage().contains("域名出售"));
    }
    @Test public void scriptChallengeIsNotMisreportedAsNoMatchingBook()throws Exception {
        Pages.html.put("/search","<script>var arg1='challenge';document.cookie='acw_sc__v2=example';</script>");
        Source.Invalid error=assertThrows(Source.Invalid.class,()->new LegadoWebsiteAdapter(source()).search("蛊真人"));
        assertTrue(error.getMessage(),error.getMessage().contains("脚本验证"));
    }
    @Test public void saleWordsInAnOrdinaryBookDoNotBlockSearch()throws Exception {
        Pages.html.put("/search","<title>小说搜索</title><div class=book><a href='/book'>域名正在出售</a></div>");
        assertEquals("域名正在出售",new LegadoWebsiteAdapter(source()).search("域名").get(0).name);
    }
}
