// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
        private final boolean externalRetries;
        CallGroup(){this(false);}
        CallGroup(boolean externalRetries){this.externalRetries=externalRetries;}
        boolean handlesRetries(){return externalRetries;}
        private final Set<Call> calls=ConcurrentHashMap.newKeySet();
        private final Set<Socket> sockets=ConcurrentHashMap.newKeySet();
        private final AtomicBoolean cancelled=new AtomicBoolean();
        void add(Call call){if(cancelled.get()){call.cancel();return;}calls.add(call);if(cancelled.get()&&calls.remove(call))call.cancel();}
        void remove(Call call){calls.remove(call);}
        void add(Socket socket){if(cancelled.get()){close(socket);return;}sockets.add(socket);if(cancelled.get()&&sockets.remove(socket))close(socket);}
        void remove(Socket socket){sockets.remove(socket);}
        private void close(Socket socket){try{socket.close();}catch(IOException ignored){}}
        boolean isCancelled(){return cancelled.get();}
        void cancel(){if(cancelled.compareAndSet(false,true)){for(Call call:calls)call.cancel();calls.clear();for(Socket socket:sockets)close(socket);sockets.clear();}}
    }
    static void enterCallGroup(CallGroup group){CALL_GROUP.set(group);}
    static void leaveCallGroup(CallGroup group){if(CALL_GROUP.get()==group)CALL_GROUP.remove();}
    final String name,host,search,raw,id,group;
    final Rule results,title,author,detail,contents,chapters,chapter,link,body,cover;
    final String nextToc,nextContent;
    final LegadoSearchRequest searchRequest;
    private final OkHttpClient sourceClient;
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
            int second=((b[2]&255)<<8)|(b[3]&255);
            // RFC 6052 well-known NAT64 prefix. Validate the embedded IPv4 too,
            // so a synthesized private or reserved destination cannot bypass SSRF checks.
            if((b[0]&255)==0x00&&(b[1]&255)==0x64&&(b[2]&255)==0xff&&(b[3]&255)==0x9b){
                for(int i=4;i<12;i++)if(b[i]!=0)return false;
                try{return allowed(InetAddress.getByAddress(Arrays.copyOfRange(b,12,16)));}
                catch(UnknownHostException invalid){return false;}
            }
            // IANA global exceptions within 2001::/23 and more-specific global allocations.
            if((b[0]&255)==0x20&&(b[1]&255)==0x01&&second==1){
                boolean restZero=true;for(int i=4;i<15;i++)restZero&=b[i]==0;
                int tail=b[15]&255;
                if(restZero&&tail>=1&&tail<=3)return true;
            }
            if((b[0]&255)==0x20&&(b[1]&255)==0x01&&second==3)return true; // 2001:3::/32
            if((b[0]&255)==0x20&&(b[1]&255)==0x01&&second==4&&(b[4]&255)==1&&(b[5]&255)==0x12)return true;
            if((b[0]&255)==0x20&&(b[1]&255)==0x01&&b[2]==0&&(((b[3]&255)&0xf0)==0x20||((b[3]&255)&0xf0)==0x30))return true;
            return (x&224)==32 && !(x==63&&y==255&&second<4096) && !(x==63&&y==254)
                && !(x==32&&(y==2||y==1&&(second<512||second==0xdb8)));
        }
        boolean globalException=x==192&&y==0&&(b[2]&255)==0&&((b[3]&255)==9||(b[3]&255)==10);
        return globalException||x!=0&&x<224&&!(x==100&&y>=64&&y<128)&&!(x==198&&(y==18||y==19))
            &&!(x==192&&(y==0&&(b[2]==0||b[2]==2)||y==88&&(b[2]&255)==99))&&!(x==198&&y==51&&(b[2]&255)==100)&&!(x==203&&y==0&&(b[2]&255)==113);
    }
    private static final Dns checkedSystemDns=host->Repository.filter(Dns.SYSTEM.lookup(host),null);
    static final OkHttpClient client=new OkHttpClient.Builder()
        .cookieJar(new SessionCookies())
        .proxy(Proxy.NO_PROXY).dns(checkedSystemDns).protocols(Collections.singletonList(Protocol.HTTP_1_1))
        .connectionSpecs(Collections.singletonList(TlsPolicy.MODERN))
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(true)
        .callTimeout(14,TimeUnit.SECONDS).connectTimeout(6,TimeUnit.SECONDS).readTimeout(10,TimeUnit.SECONDS).build();

    static String httpError(int code){
        if(code==403)return "HTTP 403：服务器拒绝访问。";
        if(code==404)return "HTTP 404：仓库或页面不存在。";
        if(code==429)return "HTTP 429：服务器限制了请求频率，请稍后重试。";
        if(code>=500)return "HTTP "+code+"：服务器暂时失败，请稍后重试。";
        return "HTTP 请求失败，状态码 "+code+"。";
    }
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
        return downloadRequest(http,u,null,max);
    }
    static String downloadForm(OkHttpClient http,HttpUrl u,FormBody form,int max)throws IOException{
        if(form==null)throw new Invalid("搜索表单为空");
        return downloadRequest(http,u,form,max);
    }
    private static String downloadRequest(OkHttpClient http,HttpUrl u,FormBody form,int max)throws IOException{
        Repository trace=new Repository(http.dns()==checkedSystemDns?Dns.SYSTEM:http.dns());
        trace.note("请求 URL "+NetworkTransport.redacted(u.toString()));
        try{
            NetworkRoute route=http.dns()==checkedSystemDns?NetworkRoute.capture(NetworkRoute.applicationConnectivity):null;
            if(route!=null)trace.note(route.describe());
            return form==null?NetworkTransport.get(http,u,trace,r->NetworkTransport.text(r,max),route)
                :NetworkTransport.postForm(http,u,form,trace,r->NetworkTransport.text(r,max),route);
        }
        catch(IOException e){e.addSuppressed(new Repository.Failure(trace.explainFailure(e),trace.diagnosticTrace(),null));throw e;}
        catch(Exception e){throw new IOException("页面读取失败",e);}
    }
    static final class Rule {
        final String css,extract,replaceLiteral;
        final List<Selection> selections;
        private static final Pattern LEGACY_SELECTOR=Pattern.compile("(?i)^(class|id|tag)\\.([A-Za-z0-9_-]+)$");
        private static final Pattern INDEX=Pattern.compile("^(.*?)(?:\\.(-?[0-9]{1,4})|!(-?[0-9]{1,4}))$");
        private static boolean bareTag(String value){return value.matches("(?i)a|p|div|span|li|ul|ol|dl|dd|dt|h[1-6]|img|tr|td|th|table|tbody|section|article|font|strong|small|em|b|i|meta|input|option|children");}
        private static boolean operation(String value){return value.matches("(?i)text|textnodes|owntext|html|all|href|src|content|alt|title|value|data-[a-z0-9_-]+");}
        private static final class Selection {
            final String css,text;final int index;final boolean indexed,exclude,children;
            Selection(String css,String text,int index,boolean indexed,boolean exclude,boolean children){this.css=css;this.text=text;this.index=index;this.indexed=indexed;this.exclude=exclude;this.children=children;}
        }
        private static List<Selection> selections(String rule)throws Invalid{
            List<Selection> steps=new ArrayList<>();
            String[] parts=rule.split("@",-1);if(parts.length>8)throw new Invalid("选择器链超过 8 段");
            for(String raw:parts){
                String part=raw.trim(),text="";int index=0;boolean indexed=false,exclude=false,children=false;
                Matcher position=INDEX.matcher(part);if(position.matches()){indexed=true;exclude=position.group(3)!=null;index=Integer.parseInt(position.group(exclude?3:2));part=position.group(1);}
                Matcher match=LEGACY_SELECTOR.matcher(part);
                if(match.matches()){String kind=match.group(1).toLowerCase(Locale.ROOT);part=(kind.equals("class")?".":kind.equals("id")?"#":"")+match.group(2);}
                else if(part.startsWith("text.")){text=part.substring(5);part="*";if(text.isEmpty()||text.length()>80)throw new Invalid("文本选择器无效");}
                else if(part.equals("children")){children=true;part="*";}
                if(part.matches("^(?:class|id|tag)\\.$"))throw new Invalid("书源规则缺少选择器");
                String plain=part.replaceAll("\\[[^\\]]*\\]","");
                if(part.length()>160||!safeCss(part)||plain.matches("(?s).*(?::(?!eq\\([0-9]{1,4}\\))|\\((?![0-9]{1,4}\\))).*")||part.split(" +").length>8)
                    throw new Invalid("暂不支持此选择器；支持静态 CSS、选择器链和有限下标");
                try{if(!part.isEmpty())Jsoup.parse("").select(part);}catch(org.jsoup.select.Selector.SelectorParseException|IllegalArgumentException error){throw new Invalid("CSS 选择器无效");}
                steps.add(new Selection(part,text,index,indexed,exclude,children));
            }
            return steps;
        }
        Rule(String rule,String suffix)throws Invalid{
            String s=rule.trim().replaceFirst("(?i)^@css:","");
            if(s.length()>1024)throw new Invalid("规则过长");
            if(s.startsWith("$")){JsonRules.validate(s);css=s;extract=suffix;replaceLiteral="";selections=null;return;}
            String operationValue=suffix;
            String literal="";
            int delimiter=s.lastIndexOf('@');
            if(delimiter>=0){
                String operation=s.substring(delimiter+1).trim();
                boolean selector=operation.matches("(?i)(?:class|id|tag|text)\\..+")||bareTag(operation)||operation.matches("(?i)(?:a|p|div|span|li|dd|dl)(?:\\.-?[0-9]{1,4}|!-?[0-9]{1,4})")||operation.startsWith(".")||operation.startsWith("#")||operation.startsWith("[");
                if(!operation.isEmpty()&&!selector){
                    int remove=operation.indexOf("##");
                    if(remove>=0){literal=operation.substring(remove+2);operation=operation.substring(0,remove);
                        if(literal.isEmpty()||literal.length()>256||literal.matches("(?s).*[\\\\.^$|?*+()\\[\\]{}].*"))throw new Invalid("仅支持安全的固定文字清理规则");}
                    operation=operation.toLowerCase(Locale.ROOT);
                    if(!operation(operation))
                        throw new Invalid("暂不支持此书源取值方式 @"+operation);
                    operationValue=operation;
                    s=s.substring(0,delimiter).trim();
                }
            }
            if(!suffix.isEmpty()&&s.equalsIgnoreCase(suffix))s="";
            selections=selections(s);
            extract=operationValue;
            css=s;
            replaceLiteral=literal;
        }
        Elements all(Element root){
            if(css.startsWith("$"))return JsonRules.all(root,css);
            if(selections!=null){
                Elements scope=new Elements(root);
                for(Selection step:selections){
                    LinkedHashSet<Element> next=new LinkedHashSet<>();
                    for(Element parent:scope){
                        Elements found=step.children?parent.children():step.css.isEmpty()?new Elements(parent):parent.select(step.css);
                        if(!step.text.isEmpty()){Elements matching=new Elements();for(Element element:found)if(element.ownText().contains(step.text))matching.add(element);found=matching;}
                        int index=step.index<0?found.size()+step.index:step.index;
                        if(step.indexed&&!step.exclude){if(index>=0&&index<found.size())next.add(found.get(index));}
                        else for(int i=0;i<found.size();i++)if(!step.exclude||i!=index)next.add(found.get(i));
                    }
                    scope=new Elements(next);
                }
                return scope;
            }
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
            String allowed=" _#.*+~:,[]=\"'->()$^|";
            for(int i=0;i<s.length();i++){
                char c=s.charAt(i);
                if(!Character.isLetterOrDigit(c)&&allowed.indexOf(c)<0)return false;
            }
            return true;
        }
        String value(Element row,boolean href){
            if(css.startsWith("$"))return JsonRules.value(row,css);
            Element v=row;
            if(selections!=null)v=all(row).first();
            else if(!css.isEmpty()){
                try{if(!row.is(css))v=row.selectFirst(css);}
                catch(IllegalArgumentException e){return "";}
            }
            if(v==null)return "";
            String kind=extract.isEmpty()?(href?"href":"text"):extract;
            if(operation(kind)&&!kind.matches("text|textnodes|owntext|html|all"))return clean(v.attr(kind).trim());
            if(kind.equals("html")||kind.equals("all"))return clean(v.html().trim());
            if(kind.equals("owntext"))return clean(v.ownText().trim());
            if(kind.equals("textnodes"))return clean(v.textNodes().stream().map(TextNode::getWholeText).reduce("",String::concat).trim());
            return clean(v.text().trim());
        }
        String clean(String value){return replaceLiteral.isEmpty()?value:value.replace(replaceLiteral,"").trim();}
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
        if(raw.length()>32768||obj.optInt("bookSourceType",0)!=0||obj.optBoolean("webView",false)||!obj.optString("loginUrl","").isEmpty()||!obj.optString("jsLib","").isEmpty())
            throw new Invalid("暂不支持超大规则、非小说类型、脚本库或登录书源");
        searchRequest=new LegadoSearchRequest(base,obj.getString("searchUrl"));
        Map<String,String> headers=new LinkedHashMap<>(LegadoSearchRequest.headers(obj.optString("header",""),host));headers.putAll(searchRequest.requestHeaders);
        sourceClient=headers.isEmpty()?client:client.newBuilder().addInterceptor(chain->{
            Request.Builder request=chain.request().newBuilder();for(Map.Entry<String,String> header:headers.entrySet())request.header(header.getKey(),header.getValue());return chain.proceed(request.build());
        }).build();
        search=searchRequest.url("QIDUSEARCHWORD").toString();
        JSONObject a=obj.getJSONObject("ruleSearch"),b=obj.getJSONObject("ruleToc");
        results=rule(a,"bookList","");title=rule(a,"name","text");detail=rule(a,"bookUrl","href");
        Rule writer=null;try{if(!a.optString("author","").isEmpty())writer=rule(a,"author","text");}catch(Invalid ignored){}author=writer;
        Rule image=null;
        try{if(!a.optString("coverUrl","").isEmpty())image=rule(a,"coverUrl","src");}
        catch(Invalid ignored){} // Unsupported optional cover syntax must not disable reading.
        cover=image;
        nextToc=b.optString("nextTocUrl","").trim();
        JSONObject info=obj.optJSONObject("ruleBookInfo");
        contents=info==null||info.optString("tocUrl","").isEmpty()?null:rule(info,"tocUrl","href");
        chapters=rule(b,"chapterList","");chapter=rule(b,"chapterName","text");link=rule(b,"chapterUrl","href");
        body=rule(obj.getJSONObject("ruleContent"),"content","text");
        nextContent=obj.getJSONObject("ruleContent").optString("nextContentUrl","").trim();
        if(!nextToc.isEmpty())new Rule(nextToc,"href");if(!nextContent.isEmpty())new Rule(nextContent,"href");
        JSONObject contentRules=obj.getJSONObject("ruleContent");
        for(String field:new String[]{"webJs","payAction","sourceRegex"})if(!contentRules.optString(field,"").isEmpty())throw new Invalid("当前不执行正文脚本、付费动作或资源嗅探规则");
    }
    String resolve(String page,String relative)throws Invalid{
        HttpUrl u=url(page,host).resolve(relative);
        if(u==null||relative.isEmpty()||relative.startsWith("#"))throw new Invalid("无效链接");
        return url(u.toString(),host).toString();
    }
    String query(String key)throws Exception{
        return searchRequest.url(key).toString();
    }
    interface FormReader {Document read(String address,FormBody form)throws Exception;}
    JSONArray searchRows(String key,PageReader pages,FormReader forms)throws Exception{
        String address=query(key);FormBody form=searchRequest.form(key);
        if(form==null)return rows(address,false,false,pages);
        // Normal browser form flow: visit the same public origin to establish its anonymous session.
        pages.read(url(address,host).newBuilder().encodedPath("/").query(null).build().toString());
        Document result=forms.read(address,form);
        return rows(address,false,false,ignored->result);
    }
    Document page(String address)throws Exception{
        return page(address,false);
    }
    Document catalogPage(String address)throws Exception{return page(address,true);}
    private Document page(String address,boolean catalog)throws Exception{
        return page(address,catalog,null);
    }
    Document formPage(String address,FormBody form)throws Exception{return page(address,true,form);}
    private Document page(String address,boolean catalog,FormBody form)throws Exception{
        HttpUrl u=url(address,host);
        long started=System.nanoTime();
        String html;
        try{html=form==null?(sourceClient==client?fetch(u,(catalog?2:1)*1024*1024):download(sourceClient,u,(catalog?2:1)*1024*1024)):downloadForm(sourceClient,u,form,2*1024*1024);observeRequest(started,true);}
        catch(IOException e){if(!Thread.currentThread().isInterrupted()&&!("Canceled".equalsIgnoreCase(e.getMessage())))observeRequest(started,false);throw e;}
        String trimmed=html.trim();
        if(trimmed.startsWith("{")||trimmed.startsWith("["))return JsonRules.document(trimmed);
        if(html.chars().filter(c->c=='<').limit(50001).count()>50000)throw new Invalid("页面过于复杂");
        Document doc=Jsoup.parse(html,u.toString());
        String pageTitle=doc.title().trim().toLowerCase(Locale.ROOT);
        String visible=doc.body().text();
        if((pageTitle.equals(host)||pageTitle.equals(host.replaceFirst("^www\\.","")))
            &&(visible.contains("域名")&&visible.contains("正在出售")
                ||visible.toLowerCase(Locale.ROOT).contains("is for sale")))
            throw new Invalid("书源网站已变为域名出售页面，无法搜索或阅读；请更换来源，原有缓存保留。");
        if(visible.isEmpty()){
            String scripts=doc.select("script").html();
            if(scripts.contains("document.cookie")&&(scripts.contains("acw_sc__v2")||scripts.contains("arg1=")))
                throw new Invalid("网站要求浏览器脚本验证，当前原生书源无法读取；请更换来源或前往官网阅读。");
        }
        doc.select("script,style,iframe,form,aside,advertisement,noscript,base").remove();
        if(!catalog)doc.select("nav").remove();
        return doc;
    }
    JSONArray rows(String address,boolean toc)throws Exception{
        return rows(address,toc,false,url->page(url,toc));
    }
    interface PageReader {Document read(String address)throws Exception;}
    JSONArray completeRows(String address)throws Exception{
        return rows(address,true,true,url->page(url,true));
    }
    private static final Pattern TOTAL=Pattern.compile("共\\s*([0-9]{1,8})\\s*章");
    private static final Pattern NEXT_LINK=Pattern.compile("(?i)^(?:下一页|下页|下一頁|next(?: page)?)[ >»›]*$");
    static final class Findings {
        int invalid,expected,previews;
        String partial="";
        final List<String> errors=new ArrayList<>();
        void reject(String reason){invalid++;if(errors.size()<20)errors.add(reason);}
        TocAudit finish(JSONArray rows)throws Exception{
            TocAudit result=TocAudit.analyze(rows);
            result.malformed+=invalid;
            if(previews>0)result.issue("B","忽略最新章节预览 "+previews+" 条；相同链接已在完整正文目录中找到");
            if(!partial.isEmpty())result.issue("C",partial);
            for(String error:errors)result.issue("C",error);
            if(expected>result.rows.length())
                result.issue("C","网站标注 "+expected+" 章，实际有效链接 "+result.rows.length()+" 条，总数不符");
            return result;
        }
    }
    TocAudit inspect(String address)throws Exception{return inspect(address,url->page(url,true));}
    TocAudit inspect(String address,PageReader reader)throws Exception{
        Findings facts=new Findings();
        return facts.finish(parseRows(address,true,true,reader,facts));
    }
    JSONArray rows(String address,boolean toc,boolean complete,PageReader reader)throws Exception{
        return complete?inspect(address,reader).rows:parseRows(address,toc,false,reader,new Findings());
    }
    private JSONArray parseRows(String address,boolean toc,boolean complete,PageReader reader,Findings facts)throws Exception{
        Document doc=reader.read(address);
        int advertised=complete?advertisedTotal(doc):0;
        if(toc&&contents!=null){
            address=resolve(address,contents.value(doc,true));doc=reader.read(address);
            if(complete)advertised=Math.max(advertised,advertisedTotal(doc));
        }
        Rule next=complete&&!nextToc.isEmpty()?new Rule(nextToc,"href"):null;
        JSONArray out=new JSONArray();
        Map<String,String> seen=new HashMap<>();
        Set<String> pages=new HashSet<>();
        int chars=0;
        for(;;){
            pages.add(address);
            String more=complete?nextPage(doc,address,next):null;
            if(toc)doc.select("nav").remove();
            int before=seen.size();
            Elements selected=(toc?chapters:results).all(doc);
            if(toc){final String pageAddress=address;CatalogSections.Result filtered=CatalogSections.filter(selected,row->resolve(pageAddress,link.value(row,true)));selected=filtered.rows;facts.previews+=filtered.skipped;}
            for(Element item:selected){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("目录读取已取消");
                String label=(toc?chapter:title).value(item,false);
                if(label.isEmpty()||label.length()>160){
                    if(complete)facts.reject("第 "+pages.size()+" 页有章节标题为空或超长");
                    continue;
                }
                String destination;
                try{destination=resolve(address,(toc?link:detail).value(item,true));}
                catch(Invalid e){
                    if(complete)facts.reject("第 "+pages.size()+" 页链接无效 · "+label);
                    continue;
                }
                String previous=seen.put(destination,label);
                if(previous!=null&&!complete)continue;
                chars+=label.length()+destination.length();
                if(chars>2*1024*1024||out.length()>=10000)throw new Invalid("目录超过安全限制，未加入下载");
                JSONObject row=new JSONObject().put("name",label).put("url",destination);
                if(!toc){
                    String writer=author==null?"":author.value(item,false);
                    row.put("author",writer.substring(0,Math.min(80,writer.length())))
                        .put("sourceId",id).put("sourceName",name).put("sourceHost",host);
                    if(cover!=null)try{row.put("cover",resolve(address,cover.value(item,false)));}catch(Invalid ignored){}
                }
                out.put(row);
                if(!toc&&out.length()==50)break;
            }
            if(complete&&before==seen.size())throw new Invalid("目录不完整，第 "+pages.size()+" 页为空或未返回新章节");
            if(more==null)break;
            if(pages.contains(more)||pages.size()>=100)throw new Invalid("目录分页循环或超过 100 页，未加入下载");
            address=more;
            try{doc=reader.read(address);}
            catch(IOException e){
                if(e instanceof Invalid||e instanceof Repository.Blocked||Thread.currentThread().isInterrupted())throw e;
                facts.partial="第 "+(pages.size()+1)+" 页读取失败，仅可下载已获取的目录。"+Repository.explain(e);
                break;
            }
        }
        if(out.length()==0)throw new Invalid(toc?"未找到可用章节，请检查目录规则":"没有匹配结果，请检查关键词或书源规则");
        facts.expected=advertised;
        return out;
    }
    private static int advertisedTotal(Document doc){
        for(Element e:doc.select("h1,h2,h3,span,small,strong,.total,.count,.info")){
            Matcher m=TOTAL.matcher(e.ownText());
            if(m.find())return Integer.parseInt(m.group(1));
        }
        return 0;
    }
    private String nextPage(Document doc,String address,Rule next)throws Invalid{
        Set<String> targets=new LinkedHashSet<>();
        if(next!=null)for(Element e:next.all(doc)){
            if(e.hasClass("disabled")||"true".equals(e.attr("aria-disabled")))continue;
            String value=e instanceof JsonRules.JsonElement?JsonRules.scalar(((JsonRules.JsonElement)e).data):e.attr("href").trim();
            if(!value.isEmpty())targets.add(resolve(address,value));
        }
        // Prefer explicit source rules. Only infer ordinary same-host "next" links.
        if(targets.isEmpty())for(Element e:doc.select("a,link[rel=next]")){
            if(e.hasClass("disabled")||"true".equals(e.attr("aria-disabled")))continue;
            String label=e.text().trim();
            if(!"next".equalsIgnoreCase(e.attr("rel"))&&!NEXT_LINK.matcher(label).matches())continue;
            String href=e.attr("href").trim();
            if(href.isEmpty()&&!e.hasAttr("onclick"))continue;
            targets.add(resolve(address,href));
        }
        if(targets.size()>1)throw new Invalid("目录有多个下一页，无法确认完整顺序");
        if(targets.isEmpty()){
            if(doc.selectFirst("a:matchesOwn(加载更多章节|展开全部章节|查看更多章节),button:matchesOwn(加载更多章节|展开全部章节|查看更多章节)")!=null)
                throw new Invalid("目录尚未展开，此书源需要动态加载章节");
            if(doc.selectFirst("button:not([disabled]):matchesOwn(下一页|下页|下一頁),.pagination a[href]:matchesOwn(^[0-9]+$):not(.active),.pager a[href]:matchesOwn(^[0-9]+$):not(.active)")!=null
                    &&doc.selectFirst("a[rel=prev],a:matchesOwn(上一页|上页|上一頁)") == null)
                throw new Invalid("检测到分页但未找到下一页链接，请检查书源目录分页规则");
            return null;
        }
        return targets.iterator().next();
    }
    static int chapterNumber(String label){
        if(Character.isDigit(label.charAt(0)))return Integer.parseInt(label);
        long total=0,part=0,digit=0;
        for(char c:label.replace('两','二').replace('〇','零').toCharArray()){
            int value="零一二三四五六七八九".indexOf(c);
            if(value>=0)digit=digit*10+value;
            else{
                if(c=='万'){
                    total=(part+digit)*10000;part=0;
                }else part+=Math.max(1,digit)*(c=='千'?1000:c=='百'?100:10);
                digit=0;
            }
            if(digit>9999999||part>99999||total>99999999)return -1;
        }
        return (int)(total+part+digit);
    }
    private static final Pattern ERROR_PAGE=Pattern.compile(
        "(?i)^(?:404\\b|403\\b|502\\b|503\\b|access denied|not found|bad gateway|just a moment|安全验证|人机验证|请完成验证|页面不存在|章节不存在|请先登录|请登录后阅读|购买本章|本章为付费|系统错误|网站维护)");
    static void validateChapter(String title,String text)throws Invalid{
        String name=title==null?"":title.trim(),value=text==null?"":text.trim();
        if(name.isEmpty()||name.length()>160||name.contains("\ufffd")||ERROR_PAGE.matcher(name).find())
            throw new Invalid("章节标题异常");
        if(value.isEmpty()||name.equals(value))throw new Invalid("章节正文为空");
        if(ERROR_PAGE.matcher(value).find()||value.contains("验证码后继续"))
            throw new Invalid("获取到错误页面或访问验证");
        if(value.indexOf('\0')>=0||value.chars().filter(ch->ch==0xfffd).limit(3).count()>=3||value.contains("锟斤拷"))
            throw new Invalid("章节疑似乱码");
        if(value.length()<400&&value.matches("(?is).*(?:下载.{0,12}(?:app|客户端)|点击.{0,8}广告|扫码.{0,10}阅读|关注.{0,12}公众号|广告招租|加入.{0,8}书友群).*"))
            throw new Invalid("章节可能仅含推广信息");
        String tail=value.substring(Math.max(0,value.length()-96));
        if(value.codePointCount(0,value.length())<12||tail.matches("(?s).*(?:本章未完|本页未完|请点击下一页|下一页继续阅读|内容加载中|章节正在更新).*"))
            throw new Invalid("章节过短或正文未完整加载");
    }
    String text(String address)throws Exception{
        return downloadText(address);
    }
    String downloadText(String address)throws Exception{
        return downloadText(address,url->page(url,true));
    }
    String downloadText(String address,PageReader reader)throws Exception{
        Rule next=nextContent.isEmpty()?null:new Rule(nextContent,"href");
        Set<String> visited=new HashSet<>(),segments=new HashSet<>();
        StringBuilder result=new StringBuilder();
        while(visited.add(address)&&visited.size()<=16){
            Document doc=reader.read(address);
            Set<String> targets=new HashSet<>();
            // rel=next alone commonly points at the next chapter, never follow it here.
            for(Element e:next==null?doc.select("a"):next.all(doc)){
                if(e.hasClass("disabled")||"true".equals(e.attr("aria-disabled")))continue;
                String label=e.text().trim();
                if(next==null&&(!label.startsWith("下")||!NEXT_LINK.matcher(label).matches()))continue;
                if(label.contains("下一章")||label.contains("下章"))continue;
                String href=e instanceof JsonRules.JsonElement?JsonRules.scalar(((JsonRules.JsonElement)e).data):e.attr("href").trim();
                if(href.isEmpty()&&!e.hasAttr("onclick"))continue;
                targets.add(resolve(address,href));
            }
            if(targets.size()>1)throw new Invalid("正文分页链接不明确");
            doc.select("nav").remove();
            String segment=extract(doc);
            if(!segments.add(segment))throw new Invalid("正文分页内容重复");
            if(result.length()+segment.length()>160000)throw new Invalid("单章正文超过长度限制");
            if(result.length()>0&&result.charAt(result.length()-1)!='\n'&&!segment.isEmpty())result.append('\n');
            result.append(segment);
            if(targets.isEmpty())return result.toString();
            address=targets.iterator().next();
        }
        throw new Invalid("正文分页循环或超过 16 页");
    }
    private String extract(Document doc)throws Exception{
        if(body.css.startsWith("$")){
            String text=body.value(doc,false);
            if(text.isEmpty())throw new Invalid("章节正文为空：JSONPath 规则未匹配内容");
            if(text.length()>160000)throw new Invalid("单章正文超过长度限制");
            return text;
        }
        Elements matches=body.all(doc);
        StringBuilder out=new StringBuilder();
        Set<Element> selected=new HashSet<>(matches);
        for(Element node:matches){
            if(matches.size()>6000)throw new Invalid("正文节点过多");
            boolean nested=false;
            for(Element parent=node.parent();parent!=null;parent=parent.parent())if(selected.contains(parent)){nested=true;break;}
            if(nested)continue;
            node=node.clone();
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
            for(String p:body.clean(extracted).split("[\\r\\n]+")){
                p=p.trim();if(!p.isEmpty())out.append(p).append('\n');
                if(out.length()>160000)throw new Invalid("单章正文超过长度限制");
            }
        }
        if(out.length()==0)throw new Invalid("没有提取到正文");
        return out.toString();
    }
}
