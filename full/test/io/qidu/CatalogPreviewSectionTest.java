package io.qidu;
import org.json.*;import org.jsoup.*;import org.junit.Test;import static org.junit.Assert.*;
public class CatalogPreviewSectionTest {
 Source source()throws Exception{
  JSONObject raw=new JSONObject(Demo.json);raw.getJSONObject("ruleToc").put("chapterList","#list dd a");return new Source(raw);
 }
 @Test public void removesOnlyPreviewLinksAlsoPresentInFullSection()throws Exception{
  String html="<div id=list><dl><dt>最新章节</dt><dd><a href='/3'>第三章 海风</a></dd><dt>正文</dt>"
   +"<dd><a href='/1'>第一章 雨停</a></dd><dd><a href='/2'>第二章 灯塔</a></dd><dd><a href='/3'>第三章 海风</a></dd></dl></div>";
  TocAudit audit=source().inspect("https://sample.qidu.invalid/book",u->Jsoup.parse(html,u));
  assertEquals(3,audit.rows.length());assertEquals("第一章 雨停",audit.rows.getJSONObject(0).getString("name"));assertEquals(0,audit.duplicates);assertEquals(0,audit.missing);
 }
 @Test public void uniquePreviewChapterIsNeverSilentlyDiscarded()throws Exception{
  String html="<div id=list><dl><dt>最新章节</dt><dd><a href='/3'>第三章 海风</a></dd><dt>正文</dt><dd><a href='/1'>第一章 雨停</a></dd></dl></div>";
  TocAudit audit=source().inspect("https://sample.qidu.invalid/book",u->Jsoup.parse(html,u));assertEquals(2,audit.rows.length());
 }
}
