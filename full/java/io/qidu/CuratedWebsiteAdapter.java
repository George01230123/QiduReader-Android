// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.util.*;
import java.io.InterruptedIOException;
import okhttp3.HttpUrl;
import org.json.*;
import org.jsoup.nodes.*;

/** Local, explicitly bounded book discovery; actual catalogs and text come from the publisher. */
final class CuratedWebsiteAdapter implements WebsiteAdapter {
    static final String KIND="17k-curated-1";
    private final Source source;
    private final Source.PageReader pages;
    private final Map<String,BookInfo> books=new LinkedHashMap<>();
    private final Map<String,String> categories=new LinkedHashMap<>();
    private static long nextRequest;
    static boolean supports(Source source)throws JSONException {
        return source.host.equals("www.17k.com")&&KIND.equals(new JSONObject(source.raw).optString("_builtinAdapter"));
    }
    CuratedWebsiteAdapter(Source source)throws Exception{this(source,address->{throttle();return source.catalogPage(address);});}
    CuratedWebsiteAdapter(Source source,Source.PageReader pages)throws Exception{
        if(!supports(source))throw new Source.Invalid("内置适配器与网站不匹配");
        this.source=source;this.pages=pages;
        JSONArray rows=new JSONObject(source.raw).getJSONArray("curatedBooks");
        if(rows.length()==0||rows.length()>80)throw new Source.Invalid("内置精选书目数量无效");
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i);String url=Source.url(row.getString("url"),source.host).toString();
            String path=HttpUrl.get(url).encodedPath();if(!path.matches("/book/[0-9]{1,12}[.]html"))throw new Source.Invalid("内置作品地址无效");
            String name=LegadoWebsiteAdapter.normalizeTitle(row.getString("name")),author=row.optString("author"),category=row.optString("category");
            if(name.isEmpty()||name.length()>160||author.length()>160||category.length()>160)throw new Source.Invalid("内置作品资料无效");
            String toc="https://"+source.host+path.replace("/book/","/list/");
            books.put(url,new BookInfo(source.id,url,name,author,"官方免费精选；搜索范围为安装包内的书目，目录仅列公开免费章节。","","",toc));
            categories.put(url,category);
        }
    }
    private static synchronized void throttle()throws InterruptedIOException{
        long wait=nextRequest-System.nanoTime();
        try{if(wait>0)java.util.concurrent.TimeUnit.NANOSECONDS.sleep(wait);}
        catch(InterruptedException cancelled){Thread.currentThread().interrupt();throw new InterruptedIOException("已取消");}
        nextRequest=System.nanoTime()+java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(800);
    }
    public Info info(){return new Info(source.id,source.name,source.host,source.group,KIND);}
    Set<String> categories(){return new LinkedHashSet<>(categories.values());}
    String category(String url){return categories.getOrDefault(url,"");}
    public List<BookInfo> search(String keyword)throws Exception{
        if(keyword==null||keyword.length()>200)throw new Source.Invalid("搜索关键词无效");
        String query=keyword.trim().toLowerCase(Locale.ROOT);List<BookInfo> out=new ArrayList<>();
        for(BookInfo book:books.values()){
            String text=(book.name+" "+book.author+" "+categories.get(book.url)).toLowerCase(Locale.ROOT);
            boolean match=true;for(String term:query.split("\\s+"))if(!text.contains(term)){match=false;break;}
            if(match)out.add(book);
        }
        return Collections.unmodifiableList(out);
    }
    public BookInfo details(String url)throws Exception{
        BookInfo book=books.get(Source.url(url,source.host).toString());
        if(book==null)throw new Source.Invalid("此作品不在当前内置精选书目中");return book;
    }
    public List<Chapter> catalog(String url)throws Exception{
        BookInfo book=details(url);Document doc=pages.read(book.tocUrl);
        String id=HttpUrl.get(book.url).encodedPath().replace("/book/","").replace(".html","");
        LinkedHashMap<String,Chapter> chapters=new LinkedHashMap<>();
        for(Element a:doc.select(".Volume a[href]")){
            if(paid(a))continue;
            String target;try{target=source.resolve(book.tocUrl,a.attr("href"));}catch(Source.Invalid invalid){continue;}
            if(!HttpUrl.get(target).encodedPath().matches("/chapter/"+id+"/[0-9]{1,16}[.]html"))continue;
            String title=LegadoWebsiteAdapter.normalizeTitle(a.text());if(title.isEmpty()||title.length()>160)continue;
            chapters.putIfAbsent(target,new Chapter(title,target));
            if(chapters.size()>10000)throw new Source.Invalid("免费目录超过 10000 章");
        }
        if(chapters.isEmpty())throw new Source.Invalid("没有找到公开免费章节；站点可能变更规则或需要授权，已保留原缓存");
        return Collections.unmodifiableList(new ArrayList<>(chapters.values()));
    }
    private static boolean paid(Element a){
        for(String key:new String[]{"data-vip","data-is-vip","data-paid"})if(a.hasAttr(key)&&!a.attr(key).equals("0")&&!a.attr(key).equalsIgnoreCase("false"))return true;
        Element volume=a.closest(".Volume");Element heading=volume==null?null:volume.selectFirst("dt");
        if(heading!=null&&heading.text().matches("(?is).*(?:VIP|付费|收费|订阅).*$"))return true;
        for(Element e:a.getAllElements())for(String cls:e.classNames()){
            String s=cls.toLowerCase(Locale.ROOT);if(s.contains("vip")||s.contains("paid")||s.contains("lock"))return true;
        }
        String title=a.attr("title").toLowerCase(Locale.ROOT);
        return title.contains("vip")||title.contains("付费")||title.contains("收费")||title.contains("订阅");
    }
    public String chapter(String title,String url)throws Exception{
        HttpUrl target=Source.url(url,source.host);
        String[] parts=target.encodedPath().split("/");
        if(parts.length!=4||!target.encodedPath().matches("/chapter/[0-9]{1,12}/[0-9]{1,16}[.]html")
            ||!books.containsKey("https://"+source.host+"/book/"+parts[2]+".html"))throw new Source.Invalid("章节不属于内置作品");
        Document first=pages.read(url);Element content=first.selectFirst(".content .p");
        if(content==null)throw new Source.Invalid("免费正文未匹配；可能需要授权或网站规则已变更");
        String lead=content.text().substring(0,Math.min(400,content.text().length()));
        if(lead.matches("(?is).*(?:订阅本章|购买本章|本章为VIP|本章为付费|登录后阅读|购买后阅读|充值后阅读).*$"))throw new Source.Invalid("此章节需要授权，仅支持公开免费正文");
        String text=source.downloadText(url,address->address.equals(url)?first:pages.read(address));Source.validateChapter(title,text);return text;
    }
}
