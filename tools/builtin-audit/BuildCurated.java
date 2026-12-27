package io.qidu;
import java.nio.file.*;import java.util.*;import java.util.regex.*;import org.jsoup.*;import org.jsoup.nodes.*;import org.json.*;import okhttp3.*;
/** Developer live audit: prints only metadata/counts; never packages chapter content. */
public class BuildCurated {
 static JSONObject base()throws Exception{return new JSONObject().put("bookSourceName","17K 官方免费精选")
  .put("bookSourceUrl","https://www.17k.com").put("bookSourceGroup","玄幻·仙侠·都市·历史·科幻·游戏·言情（精选书目）")
  .put("searchUrl","/mianfei/?q={{key}}").put("_builtinAdapter",CuratedWebsiteAdapter.KIND)
  .put("ruleSearch",new JSONObject().put("bookList",".book").put("name","a@text").put("bookUrl","a@href"))
  .put("ruleToc",new JSONObject().put("chapterList",".Volume a").put("chapterName","text").put("chapterUrl","href"))
  .put("ruleContent",new JSONObject().put("content",".content .p@text"));}
 public static void main(String[] args)throws Exception{
  Path folder=Path.of(args[0]);Files.createDirectories(folder);JSONArray good=new JSONArray(),report=new JSONArray();Map<String,Integer> categories=new LinkedHashMap<>();
  Document index=Jsoup.parse(Files.readString(Path.of(args[1])),"https://www.17k.com");Set<String> ids=new LinkedHashSet<>();
  for(Element a:index.select("a[href]")){
   HttpUrl u=HttpUrl.parse(a.absUrl("href"));if(u!=null&&u.host().equals("www.17k.com")&&u.encodedPath().matches("/book/[0-9]+[.]html"))ids.add(u.encodedPath().replace("/book/","").replace(".html",""));
  }
  int attempted=0;for(String id:ids){if(good.length()>=24||attempted++>=48)break;
   JSONObject status=new JSONObject().put("bookId",id).put("checkedAt",System.currentTimeMillis());
   try{
    Thread.sleep(1000);String toc="https://www.17k.com/list/"+id+".html";String raw=Source.fetch(Source.url(toc,null),2*1024*1024);
    Document doc=Jsoup.parse(raw,toc);String name="",category="",author="";
    Element title=doc.selectFirst("a[href='/book/"+id+".html']");if(title!=null)name=title.text().trim();
    Element cate=doc.selectFirst("a[href^='/all/book/']");if(cate!=null)category=cate.text().trim();
    Element og=doc.selectFirst("meta[property='og:title']");if(og!=null){Matcher m=Pattern.compile("《(.*?)》(.*?)著-17K").matcher(og.attr("content"));if(m.find()){name=m.group(1);author=m.group(2);}}
    if(name.isEmpty()||category.isEmpty())throw new Exception("missing title/category");
    if(categories.getOrDefault(category,0)>=3){status.put("skipped","category sample full");report.put(status);continue;}
    JSONObject book=new JSONObject().put("name",name).put("author",author).put("category",category).put("url","https://www.17k.com/book/"+id+".html");
    Source source=new Source(base().put("curatedBooks",new JSONArray().put(book)));
    CuratedWebsiteAdapter adapter=new CuratedWebsiteAdapter(source,address->{if(address.equals(toc))return doc.clone();Thread.sleep(1000);return source.catalogPage(address);});
    if(adapter.search(name).size()!=1)throw new Exception("local search mismatch");
    List<WebsiteAdapter.Chapter> chapters=adapter.catalog(book.getString("url"));if(chapters.isEmpty())throw new Exception("empty free catalog");
    WebsiteAdapter.Chapter first=chapters.get(0);String body=adapter.chapter(first.title,first.url);
    if(body.length()<200)throw new Exception("short body");
    book.put("checkedAt",System.currentTimeMillis()).put("testedFreeChapters",chapters.size());good.put(book);categories.merge(category,1,Integer::sum);
    status.put("name",name).put("category",category).put("search","passed-local-curated-index").put("toc","passed-live").put("freeChapterCount",chapters.size())
     .put("content","passed-live").put("testedChapterUrl",first.url).put("bodyChars",body.length());
    Files.writeString(folder.resolve("candidate-source.json"),base().put("curatedBooks",good).toString(2));
   }catch(Exception e){status.put("failed",e.getClass().getSimpleName()+": "+e.getMessage());}
   report.put(status);Files.writeString(folder.resolve("live-report.json"),report.toString(2));System.out.println(status);
  }
  JSONObject source=base().put("curatedBooks",good).put("category",String.join("、",categories.keySet())).put("searchMode","packaged-curated-index");
  source.put("verification",new JSONObject().put("search",good.length()>0?"passed":"failed").put("toc",good.length()>0?"passed":"failed").put("content",good.length()>0?"passed":"failed").put("checkedAt",System.currentTimeMillis()));
  JSONObject manifest=new JSONObject().put("schemaVersion",1).put("version","2026.12.27-1").put("sources",new JSONArray().put(source));
  Files.writeString(folder.resolve("builtin-sources.json"),manifest.toString(2));Files.writeString(folder.resolve("live-report.json"),report.toString(2));
  System.out.println("verified_books="+good.length()+" categories="+categories.keySet());
 }
}
