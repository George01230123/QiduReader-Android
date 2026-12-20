// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import okhttp3.*;
import org.json.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import org.jsoup.select.Elements;

final class Source {
    static final String DEMO="sample.qidu.invalid";
    interface RequestObserver { void completed(long latencyMs,boolean success); }
    private static final InheritableThreadLocal<CallGroup> CALL_GROUP=new InheritableThreadLocal<>();
    static final class CallGroup {
        private final Set<Call> calls=ConcurrentHashMap.newKeySet();
        private final AtomicBoolean cancelled=new AtomicBoolean();
        void add(Call call){if(cancelled.get()){call.cancel();return;}calls.add(call);if(cancelled.get()&&calls.remove(call))call.cancel();}
        void remove(Call call){calls.remove(call);}
        void cancel(){if(cancelled.compareAndSet(false,true)){for(Call call:calls)call.cancel();calls.clear();}}
    }
    static void enterCallGroup(CallGroup group){CALL_GROUP.set(group);}
    static void leaveCallGroup(CallGroup group){if(CALL_GROUP.get()==group)CALL_GROUP.remove();}
    final String name,host,search,raw,id,group;
    final Rule results,title,author,detail,contents,chapters,chapter,link,body;
    private RequestObserver requestObserver;
    static class Invalid extends IOException { Invalid(String message){super(message);} }
    void setRequestObserver(RequestObserver observer){requestObserver=observer;}
    void observeRequest(long started,boolean success){
        if(requestObserver==null||host.equals(DEMO)||Thread.currentThread().isInterrupted())return;
        long latency=java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(Math.max(0,System.nanoTime()-started));
        try{requestObserver.completed(latency,success);}catch(RuntimeException ignored){}
    }
    static HttpUrl url(String value,String expected) throws Invalid {
        if(value.length()>4096)throw new Invalid("链接过长");
        HttpUrl u=HttpUrl.parse(value);
        if(value.contains("\\") || u==null || !u.isHttps() || u.port()!=443
            || !u.username().isEmpty() || !u.password().isEmpty()
            || !u.host().matches("[a-z0-9.-]+\\.[a-z]{2,63}") || u.host().endsWith(".local")
            || u.host().endsWith(".localhost") || (expected!=null&&!expected.equals(u.host())))
            throw new Invalid("只允许同域名的 HTTPS 链接（443 端口）");
        return u.newBuilder().fragment(null).build();
    }
    static CallGroup currentGroup(){return CALL_GROUP.get();}
    static boolean mapped(byte[] b){
        if(b.length!=16||b[10]!=-1||b[11]!=-1)return false;
        for(int i=0;i<10;i++)if(b[i]!=0)return false;
        return true;
    }
    static boolean allowed(InetAddress a){
        if(mapped(a.getAddress())){
            try{return allowed(InetAddress.getByAddress(Arrays.copyOfRange(a.getAddress(),12,16)));}
            catch(UnknownHostException invalid){return false;}
        }
        if(a.isAnyLocalAddress()||a.isLoopbackAddress()||a.isSiteLocalAddress()
            ||a.isLinkLocalAddress()||a.isMulticastAddress())return false;
        byte[] b=a.getAddress();int x=b[0]&255,y=b[1]&255;
        if(b.length==16){
            int prefix=((b[2]&255)<<8)|(b[3]&255);
            return (x&224)==32 && !(x==63&&y==255&&prefix<4096) && !(x==63&&y==254) && !(x==32&&(y==2||y==1&&(prefix<512||prefix==0xdb8)));
        }
        return x!=0&&x<224&&!(x==100&&y>=64&&y<128)&&!(x==198&&(y==18||y==19))
            &&!(x==192&&(y==0&&(b[2]==0||b[2]==2)||y==88&&(b[2]&255)==99))&&!(x==198&&y==51&&(b[2]&255)==100)&&!(x==203&&y==0&&(b[2]&255)==113);
    }
    static final OkHttpClient client=new OkHttpClient.Builder()
        .proxy(Proxy.NO_PROXY).dns(host->Repository.filter(Dns.SYSTEM.lookup(host),null)).protocols(Collections.singletonList(Protocol.HTTP_1_1))
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .callTimeout(14,TimeUnit.SECONDS).connectTimeout(6,TimeUnit.SECONDS).build();

    static String read(InputStream in,int limit)throws IOException{
        try(InputStream input=in;ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192];
            for(int n;(n=input.read(buf))!=-1;){
                if(out.size()+n>limit)throw new Invalid("文件或页面超过大小限制");
                out.write(buf,0,n);
            }
            return out.toString("UTF-8").replace("\ufeff","");
        }
    }
    static String fetch(HttpUrl u,int max)throws IOException{
        if(u.host().equals(DEMO))return Demo.html(u);
        if(u.host().endsWith(".invalid"))throw new Invalid("无效示例域名");
        return download(client,u,max);
    }
    static String download(OkHttpClient http,HttpUrl u,int max)throws IOException{
        Request request=new Request.Builder().url(u).header("User-Agent","QiduReader/0.4").build();
        Call call=http.newCall(request);CallGroup group=CALL_GROUP.get();if(group!=null)group.add(call);
        try(Response r=call.execute()){
            if(!r.isSuccessful()||r.body()==null)throw new Invalid("网站返回 HTTP "+r.code()+"，不跟随重定向");
            return read(r.body().byteStream(),max);
        }finally{if(group!=null)group.remove(call);}
    }
    static final class Rule {
        final String css,extract;
        Rule(String rule,String suffix)throws Invalid{
            String s=rule.trim().replaceFirst("(?i)^@css:","");
            String operationValue=suffix;
            if(s.startsWith("class."))s="."+s.substring(6);
            else if(s.startsWith("id."))s="#"+s.substring(3);
            else if(s.startsWith("tag."))s=s.substring(4);
            if(!suffix.isEmpty()&&s.equalsIgnoreCase(suffix))s="";
            int delimiter=s.lastIndexOf('@');
            if(delimiter>=0){
                String operation=s.substring(delimiter+1).trim().toLowerCase(Locale.ROOT);
                if(!operation.isEmpty()){
                    if(!operation.matches("text|textnodes|owntext|html|all|href|src"))
                        throw new Invalid("暂不支持此书源取值方式 @"+operation);
                    operationValue=operation;
                    s=s.substring(0,delimiter).trim();
                }
            }
            if(s.startsWith("@css:"))s=s.substring(5);
            if(s.matches("^(?:class|id|tag)\\.$"))throw new Invalid("书源规则缺少选择器");
            if(s.length()>160||s.matches(".*\\.\\d+$")||!safeCss(s)||s.split(" +").length>8)
                throw new Invalid("暂不支持此规则，支持简单 CSS、@text 和 @href");
            extract=operationValue;
            css=s;
            try{if(!css.isEmpty())Jsoup.parse("").select(css);}
            catch(IllegalArgumentException e){throw new Invalid("CSS 选择器无效");}
        }
        Elements all(Element root){
            if(css.isEmpty())return new Elements(root);
            Elements matches=new Elements();
            try{
                Elements selected=root.select(css);
                if(root.is(css)&&!selected.contains(root))matches.add(root);
                matches.addAll(selected);
            }
            catch(IllegalArgumentException ignored){}
            return matches;
        }
        static boolean safeCss(String s){
            String allowed=" _#.*+~:,[]=\"'->";
            for(int i=0;i<s.length();i++){
                char c=s.charAt(i);
                if(!Character.isLetterOrDigit(c)&&allowed.indexOf(c)<0)return false;
            }
            return true;
        }
        String value(Element row,boolean href){
            Element v=row;
            if(!css.isEmpty()){
                try{if(!row.is(css))v=row.selectFirst(css);}
                catch(IllegalArgumentException e){return "";}
            }
            if(v==null)return "";
            String kind=href?"href":extract;
            if(kind.equals("href")||kind.equals("src"))return v.attr(kind).trim();
            if(kind.equals("html")||kind.equals("all"))return v.html().trim();
            if(kind.equals("owntext"))return v.ownText().trim();
            if(kind.equals("textnodes"))return v.textNodes().stream().map(TextNode::getWholeText).reduce("",String::concat).trim();
            return v.text().trim();
        }
    }
    static Rule rule(JSONObject obj,String key,String attr)throws Exception{
        String s=obj.optString(key,"").trim();
        if(s.isEmpty())throw new Invalid("缺少规则 "+key);
        return new Rule(s,attr);
    }
    Source(JSONObject obj)throws Exception{
        raw=obj.toString();
        name=obj.getString("bookSourceName").trim();
        if(name.isEmpty()||name.length()>50||name.matches("(?s).*[\\p{Cc}\\p{Cf}].*"))throw new Invalid("书源名称无效");
        HttpUrl base=url(obj.getString("bookSourceUrl"),null);
        host=base.host();
        group=obj.optString("bookSourceGroup","").trim();
        id=Library.sourceId(host,name);
        if(raw.length()>32768||obj.optInt("bookSourceType",0)!=0
            ||!obj.optString("loginUrl","").isEmpty()||!obj.optString("header","").isEmpty()
            ||!obj.optString("jsLib","").isEmpty()||raw.toLowerCase(Locale.ROOT).matches("(?s).*(@js:|<js|javascript:|webview\":true).*"))
            throw new Invalid("仅支持无需脚本、请求头或登录的小说书源");
        String query=obj.getString("searchUrl").replace("{{page}}","1");
        if(!query.contains("{{key}}")||query.replace("{{key}}","").matches("(?s).*[{},].*"))
            throw new Invalid("搜索地址需包含 {{key}}，仅支持 GET");
        search=resolve(base.toString(),query.replace("{{key}}","QIDUSEARCHWORD"));
        if(!search.contains("QIDUSEARCHWORD"))throw new Invalid("搜索参数无效");
        JSONObject a=obj.getJSONObject("ruleSearch"),b=obj.getJSONObject("ruleToc");
        results=rule(a,"bookList","");title=rule(a,"name","text");detail=rule(a,"bookUrl","href");
        author=a.optString("author","").isEmpty()?null:rule(a,"author","text");
        JSONObject info=obj.optJSONObject("ruleBookInfo");
        contents=info==null||info.optString("tocUrl","").isEmpty()?null:rule(info,"tocUrl","href");
        chapters=rule(b,"chapterList","");chapter=rule(b,"chapterName","text");link=rule(b,"chapterUrl","href");
        body=rule(obj.getJSONObject("ruleContent"),"content","text");
    }
    String resolve(String page,String relative)throws Invalid{
        HttpUrl u=url(page,host).resolve(relative);
        if(u==null||relative.isEmpty()||relative.startsWith("#"))throw new Invalid("无效链接");
        return url(u.toString(),host).toString();
    }
    String query(String key)throws Exception{
        return url(search.replace("QIDUSEARCHWORD",URLEncoder.encode(key,"UTF-8").replace("+","%20")),host).toString();
    }
    Document page(String address)throws Exception{
        HttpUrl u=url(address,host);
        long started=System.nanoTime();
        String html;
        try{html=fetch(u,1024*1024);observeRequest(started,true);}
        catch(IOException e){if(!Thread.currentThread().isInterrupted()&&!("Canceled".equalsIgnoreCase(e.getMessage())))observeRequest(started,false);throw e;}
        if(html.chars().filter(c->c=='<').limit(50001).count()>50000)throw new Invalid("页面过于复杂");
        Document doc=Jsoup.parse(html,u.toString());
        doc.select("script,style,iframe,form,nav,aside,advertisement,noscript,base").remove();
        return doc;
    }
    JSONArray rows(String address,boolean toc)throws Exception{
        Document doc=page(address);
        if(toc&&contents!=null){
            address=resolve(address,contents.value(doc,true));doc=page(address);
        }
        JSONArray out=new JSONArray();Set<String> seen=new HashSet<>();
        for(Element item:(toc?chapters:results).all(doc)){
            String label=(toc?chapter:title).value(item,false);
            if(label.isEmpty()||label.length()>160)continue;
            String destination;
            try{destination=resolve(address,(toc?link:detail).value(item,true));}
            catch(Invalid e){continue;}
            if(!seen.add(destination))continue;
            String writer=toc||author==null?"":author.value(item,false);
            out.put(new JSONObject().put("name",label).put("url",destination).put("author",writer.substring(0,Math.min(80,writer.length())))
                .put("sourceId",id).put("sourceName",name).put("sourceHost",host));
            if(out.length()>3000)throw new Invalid("单本目录超过 3000 章");
            if(!toc&&out.length()==50)break;
        }
        if(out.length()==0)throw new Invalid(toc?"未找到可用章节，请检查目录规则":"没有匹配结果，请检查关键词或书源规则");
        return out;
    }
    String text(String address)throws Exception{
        Elements matches=body.all(page(address));
        StringBuilder out=new StringBuilder();
        Set<Element> selected=new HashSet<>(matches);
        for(Element node:matches){
            if(matches.size()>6000)throw new Invalid("正文节点过多");
            boolean nested=false;
            for(Element parent=node.parent();parent!=null;parent=parent.parent())if(selected.contains(parent)){nested=true;break;}
            if(nested)continue;
            String extracted;
            if(body.extract.equals("owntext"))extracted=node.ownText();
            else if(body.extract.equals("textnodes"))extracted=node.textNodes().stream().map(TextNode::getWholeText).reduce("",String::concat);
            else if(body.extract.equals("html")||body.extract.equals("all")){
                Element fragment=Jsoup.parseBodyFragment(node.html()).body();
                for(Element block:fragment.select("p,div,li,blockquote,h1,h2,h3,h4"))block.appendText("\n");
                extracted=fragment.wholeText();
            }else{
                for(Element block:node.select("p,div,li,blockquote,h1,h2,h3,h4"))block.appendText("\n");
                extracted=node.wholeText();
            }
            for(String p:extracted.split("[\\r\\n]+")){
                p=p.trim();if(!p.isEmpty())out.append(p).append('\n');
                if(out.length()>160000)throw new Invalid("单章正文超过长度限制");
            }
        }
        if(out.length()==0)throw new Invalid("没有提取到正文");
        return out.toString();
    }
}
