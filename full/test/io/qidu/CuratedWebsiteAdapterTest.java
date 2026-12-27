package io.qidu;
import org.json.*;import org.jsoup.Jsoup;import org.junit.Test;import static org.junit.Assert.*;

/** Original synthetic fixtures, not a claim about a live title. */
public class CuratedWebsiteAdapterTest {
 static JSONObject rule()throws Exception{
  return new JSONObject(Demo.json).put("bookSourceUrl","https://www.17k.com").put("bookSourceName","官方精选夹具")
   .put("_builtinAdapter","17k-curated-1").put("searchUrl","/mianfei/?q={{key}}")
   .put("ruleContent",new JSONObject().put("content",".content .p@text"))
   .put("curatedBooks",new JSONArray().put(new JSONObject().put("name","雨停以后").put("author","作者甲")
    .put("category","仙侠武侠").put("url","https://www.17k.com/book/42.html")));
 }
 @Test public void searchIsLocalAndMatchesTitleAuthorAndCategory()throws Exception{
  WebsiteAdapter adapter=new CuratedWebsiteAdapter(new Source(rule()),url->{throw new AssertionError("local search must not use network");});
  assertEquals(1,adapter.search("雨停").size());assertEquals(1,adapter.search("作者甲").size());
  assertEquals(1,adapter.search("仙侠").size());assertEquals(1,adapter.search("").size());assertTrue(adapter.search("不匹配").isEmpty());
 }
 @Test public void catalogKeepsOnlyFreeChaptersOfTheSelectedBook()throws Exception{
  WebsiteAdapter adapter=new CuratedWebsiteAdapter(new Source(rule()),url->{assertEquals("https://www.17k.com/list/42.html",url);
   return Jsoup.parse("<dl class=Volume><dd><a href='/chapter/42/1.html'>第一章 雨停</a>"
    +"<a href='/chapter/42/2.html'><span class='ellipsis vip'>第二章 收费</span></a>"
    +"<a href='/chapter/42/1.html'>第一章 雨停</a><a href='/chapter/99/3.html'>别的书</a>"
    +"<a data-vip='1' href='/chapter/42/5.html'>另一付费章</a>"
    +"<a href='https://other.example/chapter/42/4.html'>跨域</a></dd></dl>"
    +"<dl class=Volume><dt>VIP 收费卷</dt><dd><a href='/chapter/42/6.html'>收费卷章节</a></dd></dl>",url);});
  assertEquals(1,adapter.catalog("https://www.17k.com/book/42.html").size());
  assertThrows(Source.Invalid.class,()->adapter.catalog("https://www.17k.com/book/99.html"));
 }
 @Test public void bodyUsesExistingParserAndRejectsPurchasePages()throws Exception{
  WebsiteAdapter adapter=new CuratedWebsiteAdapter(new Source(rule()),url->Jsoup.parse("<div class=content><div class=p><p>雨停以后，街边的树叶仍然滴着水。</p><p>远处的灯塔亮了起来，少年回头。</p></div></div>",url));
  assertTrue(adapter.chapter("第一章","https://www.17k.com/chapter/42/1.html").contains("滴着水。\n远处"));
  WebsiteAdapter paid=new CuratedWebsiteAdapter(new Source(rule()),url->Jsoup.parse("<div class=content><div class=p>购买本章后方可继续阅读，这不是免费正文。</div></div>",url));
  assertThrows(Source.Invalid.class,()->paid.chapter("第二章","https://www.17k.com/chapter/42/2.html"));
 }
}
