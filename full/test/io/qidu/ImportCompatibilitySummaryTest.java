package io.qidu;
import java.io.*;import java.nio.charset.StandardCharsets;
import org.json.*;import org.junit.Test;import static org.junit.Assert.*;
public class ImportCompatibilitySummaryTest {
 @Test public void accountsForOtherMediaDuplicatesAndUnsupportedRules()throws Exception{
  JSONObject novel=new JSONObject(Demo.json),media=new JSONObject(Demo.json).put("bookSourceType",1),unsafe=new JSONObject(Demo.json).put("bookSourceUrl","http://example.org:8080");
  RuleStream.Result result=RuleStream.read(new ByteArrayInputStream(new JSONArray().put(novel).put(media).put(unsafe).put(novel).toString().getBytes(StandardCharsets.UTF_8)));
  assertEquals(4,result.total);assertEquals(1,result.good.size());assertEquals(Integer.valueOf(1),result.skipped.get("非小说类型"));
  assertEquals(Integer.valueOf(1),result.skipped.get("非 HTTPS 或跨域地址"));assertEquals(Integer.valueOf(1),result.skipped.get("重复书源"));
 }

 @Test public void localArrayProbePreservesBytesAndRegistryObjects()throws Exception{
  for(String text:new String[]{"\ufeff  [ "+Demo.json+"]","  { }"}){
   byte[] raw=text.getBytes(StandardCharsets.UTF_8);
   BufferedInputStream in=new BufferedInputStream(new ByteArrayInputStream(raw));
   assertEquals(text.contains("[ "),RuleStream.startsWithArray(in));
   assertArrayEquals(raw,in.readAllBytes());
  }
 }
}
