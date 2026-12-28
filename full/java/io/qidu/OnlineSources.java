// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;
import okhttp3.HttpUrl;
import org.json.*;

/** Capability-specific entry points: never describes a browser link as a native adapter. */
final class OnlineSources {
 private OnlineSources(){}
 static HttpUrl official(String platform,String keyword)throws Source.Invalid{
  if(keyword==null||keyword.trim().isEmpty()||keyword.length()>80)throw new Source.Invalid("请输入 1 至 80 个字");
  if(platform.equals("fanqie"))return new HttpUrl.Builder().scheme("https").host("fanqienovel.com").addPathSegment("search").addPathSegment(keyword.trim()).build();
  if(platform.equals("qidian"))return new HttpUrl.Builder().scheme("https").host("www.qidian.com").addPathSegment("soushu").addPathSegment(keyword.trim()+".html").build();
  throw new Source.Invalid("未知官方平台");
 }
 static Source biquge()throws Exception{
  return new Source(new JSONObject().put("bookSourceName","笔趣阁7 · 在线试用").put("bookSourceUrl","https://www.biquge7.xyz")
   .put("bookSourceGroup","在线全站关键词检索 · 需本机验证").put("searchUrl","/search?keyword={{key}}")
   .put("ruleSearch",new JSONObject().put("bookList",".tui_1_item").put("name",".title a@text").put("author",".author@text").put("bookUrl",".title a@href"))
   .put("ruleToc",new JSONObject().put("chapterList",".list li a").put("chapterName","text").put("chapterUrl","href"))
   .put("ruleContent",new JSONObject().put("content",".text@html")));
 }
 static final class Checked {
  final Source source;final JSONArray hits;final int chapters;
  Checked(Source source,JSONArray hits,int chapters){this.source=source;this.hits=hits;this.chapters=chapters;}
 }
 static Checked searchShuhaige(String keyword)throws Exception{
  Source source=ShuhaigeWebsiteAdapter.source();JSONArray rows=new JSONArray();
  for(WebsiteAdapter.BookInfo book:Library.createAdapter(source).search(keyword))rows.put(new JSONObject()
   .put("name",book.name).put("author",book.author).put("url",book.url).put("sourceId",source.id).put("sourceName",source.name).put("sourceHost",source.host));
  return new Checked(source,rows,0);
 }
 static void checkExisting(Source candidate,String existingRaw)throws Source.Invalid{
  if(existingRaw!=null&&!existingRaw.isEmpty()&&!existingRaw.equals(candidate.raw))throw new Source.Invalid("已有同名书源包含自定义配置，试用不会覆盖。请从已启用的原生在线来源搜索。");
 }
 static Checked searchBiquge(String keyword,Source.PageReader injected)throws Exception{
  if(keyword==null||keyword.trim().isEmpty()||keyword.length()>80)throw new Source.Invalid("请输入 1 至 80 个字");
  Source source=biquge();Source.PageReader pages=injected==null?source::catalogPage:injected;
  JSONArray hits=source.rows(source.query(keyword.trim()),false,false,pages);
  return new Checked(source,hits,0);
 }
 static Checked checkBiquge(String keyword,Source.PageReader injected)throws Exception{
  Checked searched=searchBiquge(keyword,injected);Source source=searched.source;JSONArray hits=searched.hits;
  Source.PageReader pages=injected==null?source::catalogPage:injected;
  if(hits.length()==0)throw new Source.Invalid("此关键词没有结果；候选源未启用");
  JSONArray toc=source.rows(hits.getJSONObject(0).getString("url"),true,true,pages);
  if(toc.length()==0)throw new Source.Invalid("目录未通过检查；候选源未启用");
  JSONObject first=toc.getJSONObject(0);String text=source.downloadText(first.getString("url"),pages);
  Source.validateChapter(first.getString("name"),text);
  return new Checked(source,hits,toc.length());
 }
}
