package io.qidu;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;import org.junit.Test;import static org.junit.Assert.*;
public class SearchBatchTest {
 @Test public void distinguishesEmptySearchFromTransportFailureAndKeepsOtherHits()throws Exception{
  SearchBatch.Result result=SearchBatch.run(Arrays.asList("working","empty","broken"),1000,id->{
   if(id.equals("broken"))throw new java.net.SocketException("Connection reset");
   return id.equals("empty")?new JSONArray():new JSONArray().put(new JSONObject().put("name","测试书"));
  },(done,total,hits)->{});
  assertEquals(1,result.hits.get("working").length());assertEquals(0,result.hits.get("empty").length());
  assertFalse(result.hits.containsKey("broken"));assertTrue(result.failures.get("broken") instanceof java.net.SocketException);
 }
 @Test public void slowSourceCannotHoldCompletedHitsIndefinitely()throws Exception{
  CountDownLatch stopped=new CountDownLatch(1);
  SearchBatch.Result result=SearchBatch.run(Arrays.asList("working","slow"),500,id->{
   if(id.equals("slow")){try{Thread.sleep(10000);}finally{stopped.countDown();}}
   return new JSONArray().put("hit");
  },(done,total,hits)->{});
  assertEquals(1,result.hits.get("working").length());assertTrue(result.failures.get("slow") instanceof java.net.SocketTimeoutException);
  assertTrue(stopped.await(2,TimeUnit.SECONDS));
 }
}
