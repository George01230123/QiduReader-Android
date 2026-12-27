package io.qidu;
import org.json.*;import org.jsoup.Jsoup;import org.junit.Test;import static org.junit.Assert.*;
public class OnlineSourcesTest {
 @Test public void searchDoesNotFetchFirstBooksCatalogOrChapter()throws Exception{
  int[] calls={0};OnlineSources.Checked result=OnlineSources.searchBiquge("测试书",url->{
   calls[0]++;assertTrue("search must not depend on catalog or chapter",url.contains("/search?"));
   return Jsoup.parse("<div class=tui_1_item><div class=title><a href='/book/1'>测试书</a></div></div>",url);
  });assertEquals(1,calls[0]);assertEquals(1,result.hits.length());assertEquals(0,result.chapters);
 }
 @Test public void candidateSearchUsesKeywordAndValidatesTocAndBody()throws Exception{
  int[] calls={0};OnlineSources.Checked result=OnlineSources.checkBiquge("新书名",url->{calls[0]++;
   if(url.contains("/search?")){assertTrue(url.contains("keyword="));return Jsoup.parse("<div class=tui_1_item><div class=title><a href='/book/1'>新书名</a></div><div class=author>作者甲</div></div>",url);}
   if(url.endsWith("/book/1"))return Jsoup.parse("<div class=list><li><a href='/chapter/1'>第一章 雨停</a></li></div>",url);
   return Jsoup.parse("<div class=text><p>雨停以后，街边的树叶仍然滴着水。</p><p>少年回头，看见灯塔的光。</p></div>",url);
  });assertEquals(3,calls[0]);assertEquals(1,result.hits.length());assertEquals(1,result.chapters);
 }
 @Test public void failedCandidateIsNeverReturnedAsVerified(){
  assertThrows(Exception.class,()->OnlineSources.checkBiquge("任意书名",url->{throw new java.net.UnknownHostException("blocked");}));
 }
 @Test public void trialCannotReplaceAnExistingCustomizedSource()throws Exception{
  Source source=OnlineSources.biquge();OnlineSources.checkExisting(source,"");OnlineSources.checkExisting(source,source.raw);
  assertThrows(Source.Invalid.class,()->OnlineSources.checkExisting(source,new JSONObject(source.raw).put("bookSourceGroup","用户修改").toString()));
 }
 @Test public void officialSearchLinksKeepUserQueryOnTheOfficialHost()throws Exception{
  assertEquals("fanqienovel.com",OnlineSources.official("fanqie","甲&乙 #").host());
  assertFalse(OnlineSources.official("fanqie","甲&乙 #").toString().contains("#"));
  assertEquals("www.qidian.com",OnlineSources.official("qidian","三体").host());
  assertThrows(Source.Invalid.class,()->OnlineSources.official("evil","key"));
 }
}
