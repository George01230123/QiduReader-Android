package io.qidu;
import java.nio.file.*;import java.util.*;import org.json.*;
public class CheckCuratedTail {
 public static void main(String[] args)throws Exception{
  Path folder=Path.of(args[0]);JSONObject manifest=new JSONObject(Files.readString(folder.resolve("builtin-sources.json")));
  JSONObject entry=manifest.getJSONArray("sources").getJSONObject(0);JSONArray original=entry.getJSONArray("curatedBooks"),retained=new JSONArray(),report=new JSONArray();Set<String> cats=new LinkedHashSet<>();
  for(int i=0;i<original.length();i++){
   JSONObject book=original.getJSONObject(i),row=new JSONObject().put("name",book.getString("name"));
   try{
    JSONObject raw=new JSONObject(entry.toString()).put("curatedBooks",new JSONArray().put(book));Source source=new Source(raw);WebsiteAdapter adapter=new CuratedWebsiteAdapter(source);
    List<WebsiteAdapter.Chapter> chapters=adapter.catalog(book.getString("url"));WebsiteAdapter.Chapter last=chapters.get(chapters.size()-1);
    String body=adapter.chapter(last.title,last.url);if(body.length()<200)throw new Exception("short last free chapter");
    book.put("testedLastFreeChapter",last.url).put("lastFreeBodyChars",body.length());retained.put(book);cats.add(book.getString("category"));
    row.put("lastFreeChapter",last.url).put("chars",body.length()).put("status","passed-live");
   }catch(Exception e){row.put("status","excluded").put("error",e.toString());}
   report.put(row);Files.writeString(folder.resolve("tail-report.json"),report.toString(2));System.out.println(row);
  }
  entry.put("curatedBooks",retained).put("bookSourceGroup",String.join("·",cats)+"（精选书目）").put("category",String.join("、",cats));
  entry.getJSONObject("verification").put("checkedAt",System.currentTimeMillis());
  Files.writeString(folder.resolve("builtin-sources.json"),manifest.toString(2));System.out.println("retained="+retained.length()+" categories="+cats.size());
 }
}
