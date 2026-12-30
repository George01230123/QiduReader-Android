package io.qidu;
import java.nio.charset.*;
import okhttp3.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class LegadoSearchRequestTest {
 @Test public void postFormEncodesKeywordWithoutInjectingExtraFields()throws Exception{
  LegadoSearchRequest spec=new LegadoSearchRequest(HttpUrl.get("https://example.org/"),"/search,{\"method\":\"POST\",\"body\":\"searchtype=all&searchkey={{key}}&page={{page}}\"}");
  assertEquals("https://example.org/search",spec.url("雨 & admin=true").toString());
  FormBody body=spec.form("雨 & admin=true");assertEquals(3,body.size());assertEquals("雨 & admin=true",body.value(1));assertEquals("1",body.value(2));
 }
 @Test public void getAndGbkPostKeepTheirDeclaredEncoding()throws Exception{
  LegadoSearchRequest get=new LegadoSearchRequest(HttpUrl.get("https://example.org/"),"/s?q={{key}}&p={{page}}");
  assertEquals("雨 &",get.url("雨 &").queryParameter("q"));assertNull(get.form("雨"));
  LegadoSearchRequest post=new LegadoSearchRequest(HttpUrl.get("https://example.org/"),"/s,{\"method\":\"POST\",\"charset\":\"GB2312\",\"body\":\"q={{key}}\"}");
  assertEquals("%D3%EA",post.form("雨").encodedValue(0));
 }
 @Test public void scriptedOptionsUnsafeHeadersAndCrossHostRequestsAreRejected(){
  for(String value:new String[]{"/s,{\"method\":\"DELETE\",\"body\":\"q={{key}}\"}","/s,{\"method\":\"POST\",\"body\":\"q={{key}}\",\"webView\":true}","https://other.example/s?q={{key}}","/s,{\"method\":\"POST\",\"body\":\"q={{key}}\",\"headers\":{\"Cookie\":\"private=1\"}}","{{java.get()}}/s?q={{key}}"})
   assertThrows(value,Source.Invalid.class,()->new LegadoSearchRequest(HttpUrl.get("https://example.org/"),value));
 }
 @Test public void onlyStaticBoundedHeadersAreAccepted()throws Exception{
  assertEquals("Reader Fixture",LegadoSearchRequest.headers("{\"User-Agent\":\"Reader Fixture\",\"Referer\":\"https://example.org/\"}","example.org").get("User-Agent"));
  for(String value:new String[]{"{\"User-Agent\":\"x\\r\\nInjected: true\"}","{\"Referer\":\"https://other.example/\"}","{\"Authorization\":\"secret\"}","{\"User-Agent\":\"{{java.get()}}\"}"})assertThrows(Source.Invalid.class,()->LegadoSearchRequest.headers(value,"example.org"));
  assertThrows(Source.Invalid.class,()->LegadoSearchRequest.headers("{\"User-Agent\":\"中文\"}","example.org"));
 }
 @Test public void oversizedUrlOptionsAreRejectedBeforeParsingNestedData(){
  String options="/s,{\"method\":\"POST\",\"body\":\"q={{key}}\"}"+" ".repeat(9000);
  assertThrows(Source.Invalid.class,()->new LegadoSearchRequest(HttpUrl.get("https://example.org/"),options));
 }
 @Test public void adapterUsesAnonymousHomeThenPostAndNeverGetsSearchUrl()throws Exception{
  JSONObject raw=new JSONObject(Demo.json).put("searchUrl","/search,{\"method\":\"POST\",\"body\":\"q={{key}}\"}");
  Source source=new Source(raw);java.util.List<String> calls=new java.util.ArrayList<>();
  LegadoWebsiteAdapter adapter=new LegadoWebsiteAdapter(source,url->{calls.add("GET "+url);return org.jsoup.Jsoup.parse("<html></html>",url);},(url,body)->{
   calls.add("POST "+url);assertEquals("雨停",body.value(0));return org.jsoup.Jsoup.parse("<div class=book><a href='/book'>雨停以后</a></div>",url);
  });
  assertEquals("雨停以后",adapter.search("雨停").get(0).name);assertEquals(java.util.Arrays.asList("GET https://sample.qidu.invalid/","POST https://sample.qidu.invalid/search"),calls);
 }
}
