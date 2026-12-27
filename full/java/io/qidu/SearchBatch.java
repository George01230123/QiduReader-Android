// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.util.*;
import java.util.concurrent.*;
import org.json.JSONArray;

/** Independent source outcomes. A broken source must not erase another source's hits. */
final class SearchBatch {
 interface Search { JSONArray search(String id)throws Exception; }
 interface Progress { void completed(int done,int total,int hits); }
 static final class Result {
  final Map<String,JSONArray> hits=new LinkedHashMap<>();
  final Map<String,Exception> failures=new LinkedHashMap<>();
 }
 static Result run(List<String> ids,long timeoutMs,Search search,Progress progress)throws Exception{
  Result result=new Result();if(ids.isEmpty())return result;
  Source.CallGroup calls=new Source.CallGroup();
  ExecutorService pool=Executors.newFixedThreadPool(Math.min(3,ids.size()));
  CompletionService<Map.Entry<String,JSONArray>> completed=new ExecutorCompletionService<>(pool);
  Set<String> pending=new LinkedHashSet<>(ids);
  Map<String,Exception> errors=new ConcurrentHashMap<>();
  long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(timeoutMs);
  try{
   for(String id:pending)completed.submit(()->{
    Source.enterCallGroup(calls);
    try{return new AbstractMap.SimpleImmutableEntry<>(id,search.search(id));}
    catch(Exception e){errors.put(id,e);return new AbstractMap.SimpleImmutableEntry<>(id,new JSONArray());}
    finally{Source.leaveCallGroup(calls);}
   });
   int hits=0,total=pending.size();
   while(!pending.isEmpty()){
    long remaining=deadline-System.nanoTime();if(remaining<=0)break;
    Future<Map.Entry<String,JSONArray>> future=completed.poll(remaining,TimeUnit.NANOSECONDS);if(future==null)break;
    Map.Entry<String,JSONArray> entry=future.get();String id=entry.getKey();pending.remove(id);
    if(errors.containsKey(id))result.failures.put(id,errors.get(id));
    else{result.hits.put(id,entry.getValue());hits+=entry.getValue().length();}
    progress.completed(total-pending.size(),total,hits);
   }
   for(String id:pending)result.failures.put(id,new java.net.SocketTimeoutException("本轮多源搜索已达时限，可单独重试此来源"));
   return result;
  }finally{calls.cancel();pool.shutdownNow();}
 }
}
