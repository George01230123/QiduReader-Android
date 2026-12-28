// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.util.*;
import okhttp3.FormBody;
import org.json.*;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/** Native public search form; no script execution, login or persistent cookies. */
final class ShuhaigeWebsiteAdapter implements WebsiteAdapter {
    static final String KIND="shuhaige-native-1",HOST="www.shuhaige.net";
    interface FormReader {Document read(String url,FormBody form)throws Exception;}
    private final Source source;
    private final Source.PageReader pages;
    private final FormReader forms;
    private final LegadoWebsiteAdapter delegate;
    static Source source()throws Exception{
        return new Source(new JSONObject().put("bookSourceName","书海阁 · 原生搜索").put("bookSourceUrl","https://"+HOST)
            .put("_builtinAdapter",KIND).put("bookSourceGroup","原生关键词搜索 · 玄幻仙侠都市历史科幻")
            .put("searchUrl","/search.html?searchtype=all&searchkey={{key}}")
            .put("ruleSearch",new JSONObject().put("bookList","#sitembox dl").put("name","h3 a@text").put("author",".book_other span:eq(0)@text").put("bookUrl","h3 a@href"))
            .put("ruleBookInfo",new JSONObject().put("name","#info h1@text").put("author","#info p:eq(0) a@text").put("intro","#intro@text"))
            .put("ruleToc",new JSONObject().put("chapterList","#list dd a").put("chapterName","text").put("chapterUrl","href"))
            .put("ruleContent",new JSONObject().put("content","#content@html")));
    }
    static boolean supports(Source source)throws JSONException{return HOST.equals(source.host)&&KIND.equals(new JSONObject(source.raw).optString("_builtinAdapter"));}
    private static long nextRequest;
    private static synchronized void throttle()throws java.io.InterruptedIOException{
        long wait=nextRequest-System.nanoTime();
        try{if(wait>0)java.util.concurrent.TimeUnit.NANOSECONDS.sleep(wait);}
        catch(InterruptedException stopped){Thread.currentThread().interrupt();throw new java.io.InterruptedIOException("已取消");}
        nextRequest=System.nanoTime()+java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(800);
    }
    ShuhaigeWebsiteAdapter(Source source)throws Exception{this(source,url->{throttle();return source.catalogPage(url);},
        (url,form)->{throttle();return source.formPage(url,form);});}
    ShuhaigeWebsiteAdapter(Source source,Source.PageReader pages,FormReader forms)throws Exception{
        if(!supports(source))throw new Source.Invalid("原生适配器与网站不匹配");
        this.source=source;this.pages=pages;this.forms=forms;delegate=new LegadoWebsiteAdapter(source,pages);
    }
    public Info info(){return new Info(source.id,source.name,source.host,source.group,KIND);}
    public List<BookInfo> search(String keyword)throws Exception{
        if(keyword==null||keyword.trim().isEmpty()||keyword.length()>80)throw new Source.Invalid("请输入 1 至 80 个字");
        String root="https://"+HOST+"/",endpoint=root+"search.html";
        // The normal public form needs the anonymous session issued by the home page.
        pages.read(root);
        Document result=forms.read(endpoint,new FormBody.Builder().add("searchtype","all").add("searchkey",keyword.trim()).build());
        JSONArray rows=source.rows(endpoint,false,false,url->result);List<BookInfo> books=new ArrayList<>();
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i);String url=row.getString("url");
            books.add(new BookInfo(source.id,url,LegadoWebsiteAdapter.normalizeTitle(row.getString("name")),row.optString("author"),"","","",url));
        }
        return Collections.unmodifiableList(books);
    }
    public BookInfo details(String url)throws Exception{return delegate.details(url);}
    public List<Chapter> catalog(String url)throws Exception{
        String address=Source.url(url,source.host).toString();Document doc=pages.read(address).clone();
        Element list=doc.selectFirst("#list dl");
        if(list!=null){
            Element body=null;boolean latest=false;
            for(Element node:list.children())if(node.tagName().equals("dt")){
                if(node.text().contains("最新章节"))latest=true;
                if(node.text().trim().endsWith("正文")){body=node;break;}
            }
            if(latest&&body==null)throw new Source.Invalid("未找到完整正文目录，已拒绝把最新章节预览当成全书目录");
            if(body!=null)for(Element node:new ArrayList<>(list.children())){if(node==body)break;node.remove();}
        }
        return new LegadoWebsiteAdapter(source,next->next.equals(address)?doc:pages.read(next)).catalog(address);
    }
    public String chapter(String title,String url)throws Exception{return delegate.chapter(title,url);}
}
