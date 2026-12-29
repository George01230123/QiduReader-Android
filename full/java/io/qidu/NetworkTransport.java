// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.io.*;
import java.net.*;
import java.nio.charset.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.*;
import javax.net.ssl.SSLException;
import okhttp3.*;

/** Bounded GET and native search-form transport. Each hop pins only vetted addresses. */
final class NetworkTransport {
    private NetworkTransport(){}
    interface Reader<T>{T read(Response response)throws Exception;}
    static String redacted(String raw){
        HttpUrl u=HttpUrl.parse(raw);
        if(u==null)return "[无效 URL，已隐藏]";
        return u.newBuilder().username("").password("").query(null).fragment(null).build().toString()
            +(u.query()!=null?"?[参数已隐藏]":"");
    }
    static boolean retryable(IOException e){
        if(TlsFailures.certificate(e)!=null||TlsFailures.negotiation(e)!=null)return false;
        if(e instanceof SSLException){
            for(Throwable cause=e;cause!=null;cause=cause.getCause())if(cause instanceof SocketException||cause instanceof SocketTimeoutException||cause instanceof EOFException)return true;
            if(e instanceof javax.net.ssl.SSLHandshakeException&&e.getMessage()!=null&&e.getMessage().toLowerCase(Locale.ROOT).contains("connection reset"))return true;
            return false;
        }
        return !(e instanceof Source.Invalid||e instanceof UnknownHostException
            ||e instanceof java.net.ProtocolException||Thread.currentThread().isInterrupted())
            &&(e instanceof SocketException||e instanceof SocketTimeoutException||e instanceof EOFException);
    }
    static <T>T get(OkHttpClient base,HttpUrl initial,Repository trace,Reader<T> reader)throws Exception{
        return get(base,initial,trace,reader,null);
    }
    static <T>T get(OkHttpClient base,HttpUrl initial,Repository trace,Reader<T> reader,NetworkRoute route)throws Exception{
        return get(base,initial,trace,reader,route,90000);
    }
    static <T>T get(OkHttpClient base,HttpUrl initial,Repository trace,Reader<T> reader,NetworkRoute route,long budgetMillis)throws Exception{
        if(budgetMillis<1||budgetMillis>600000)throw new IllegalArgumentException("请求时限必须在 1 ms 至 10 分钟以内");
        return request(base,initial,trace,reader,route,null,budgetMillis);
    }
    static <T>T postForm(OkHttpClient base,HttpUrl initial,FormBody form,Repository trace,Reader<T> reader,NetworkRoute route)throws Exception{
        if(form==null||form.size()>8||form.contentLength()>4096)throw new Source.Invalid("搜索表单超过安全限制");
        return request(base,initial,trace,reader,route,form,90000);
    }
    private static <T>T request(OkHttpClient base,HttpUrl initial,Repository trace,Reader<T> reader,NetworkRoute route,FormBody form,long budgetMillis)throws Exception{
        if(route!=null){route.check();base=route.apply(base);}
        trace.note(TlsPolicy.describe(base,initial.host()));
        HttpUrl url=initial;
        long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(budgetMillis);
        for(int hop=0;;hop++){
            checkCancelled();
            if(route!=null)route.check();
            List<InetAddress> addresses=AddressHealth.order(url.host(),route!=null&&route.bound()?trace.lookup(url.host(),route.dns()):trace.lookup(url.host()));
            int index=0, repeated=0;
            for(;;){
                checkCancelled();
                if(route!=null)route.check();
                if(System.nanoTime()>=deadline)throw new SocketTimeoutException("请求总时限已到");
                InetAddress selected=addresses.get(index);
                final String host=url.host();
                OkHttpClient http=base.newBuilder().dns(h->{
                    if(!host.equals(h))throw new UnknownHostException("目标域名改变");
                    return Collections.singletonList(selected);
                }).eventListener(trace).connectionPool(new ConnectionPool(0,1,TimeUnit.SECONDS))
                    .connectTimeout(Math.min(base.connectTimeoutMillis(),3000),TimeUnit.MILLISECONDS)
                    .readTimeout(base.readTimeoutMillis(),TimeUnit.MILLISECONDS)
                    .callTimeout(Math.max(1,Math.min(base.callTimeoutMillis(),TimeUnit.NANOSECONDS.toMillis(deadline-System.nanoTime()))),TimeUnit.MILLISECONDS)
                    .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build();
                Request.Builder builder=new Request.Builder().url(url).header("User-Agent","Mozilla/5.0 (Android) QiduReader/0.4")
                    .header("Referer",initial.newBuilder().encodedPath("/").query(null).fragment(null).build().toString());
                if(form!=null)builder.post(form);
                Request request=builder.build();
                Call call=http.newCall(request);Source.CallGroup group=Source.currentGroup();if(group!=null)group.add(call);
                trace.note("地址尝试 "+(index+1)+"/"+addresses.size()+" "+selected.getHostAddress());
                try(Response response=route==null?call.execute():route.execute(call)){
                    if(route!=null)route.check();
                    AddressHealth.success(host,selected);
                    if(response.isRedirect()){
                        url=Repository.redirect(url,response.header("Location"),hop);
                        if(response.code()==301||response.code()==302||response.code()==303)form=null;
                        trace.note("重定向 "+redacted(url.toString()));break;
                    }
                    if((response.code()==408||response.code()>=500)&&repeated<2&&(group==null||!group.handlesRetries())&&response.header("Retry-After")==null){
                        response.close();repeated++;
                        trace.note("HTTP "+response.code()+"，有限退避重试 "+repeated+"/2");
                        try{Thread.sleep(250L<<repeated);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new InterruptedIOException("已取消");}
                        continue;
                    }
                    if(!response.isSuccessful()||response.body()==null)throw new Source.Invalid(Source.httpError(response.code()));
                    trace.parsing();
                    T result=reader.read(response);
                    if(route!=null)route.check();
                    return result;
                }catch(IOException e){
                    if(route!=null)route.check();
                    if(call.isCanceled()||!retryable(e))throw e;
                    if(index+1<addresses.size()){
                        index++;trace.note("地址失败于 "+trace.failureStage()+"，切换下一合规地址");continue;
                    }
                    if(group!=null&&group.handlesRetries()||repeated>=2)throw e;
                    repeated++;index=0;
                    trace.note("已尝试全部地址；有限重试 "+repeated+"/2");
                    try{Thread.sleep(250L<<repeated);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new InterruptedIOException("已取消");}
                    if(route!=null)route.check();
                    addresses=AddressHealth.order(url.host(),route!=null&&route.bound()?trace.lookup(url.host(),route.dns()):trace.lookup(url.host()));
                }finally{if(route!=null)route.untrack(call);if(group!=null)group.remove(call);http.connectionPool().evictAll();}
            }
        }
    }
    static void checkCancelled()throws InterruptedIOException{
        Source.CallGroup group=Source.currentGroup();
        if(Thread.currentThread().isInterrupted()||group!=null&&group.isCancelled())throw new InterruptedIOException("已取消");
    }
    static String text(Response response,int max)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];
        try(InputStream in=response.body().byteStream()){
            for(int n;(n=in.read(buffer))!=-1;){if(out.size()+n>max)throw new Source.Invalid("文件或页面超过大小限制");out.write(buffer,0,n);}
        }
        byte[] bytes=out.toByteArray();
        Charset charset=null;MediaType type=response.body().contentType();
        if(type!=null)charset=type.charset();
        if(bytes.length>=3&&(bytes[0]&255)==239&&(bytes[1]&255)==187&&(bytes[2]&255)==191)charset=StandardCharsets.UTF_8;
        else if(bytes.length>=2&&(bytes[0]&255)==255&&(bytes[1]&255)==254)charset=StandardCharsets.UTF_16LE;
        else if(bytes.length>=2&&(bytes[0]&255)==254&&(bytes[1]&255)==255)charset=StandardCharsets.UTF_16BE;
        if(charset==null&&(type==null||type.subtype().contains("html"))){
            String head=new String(bytes,0,Math.min(8192,bytes.length),StandardCharsets.ISO_8859_1);
            Matcher m=Pattern.compile("(?is)<meta\\b[^>]*charset\\s*=\\s*['\"]?\\s*([a-zA-Z0-9_-]+)").matcher(head);
            if(m.find())try{charset=Charset.forName(m.group(1));}catch(IllegalArgumentException ignored){}
        }
        if(charset==null)charset=StandardCharsets.UTF_8;
        if(charset.name().equalsIgnoreCase("GB2312")||charset.name().equalsIgnoreCase("GBK"))charset=Charset.forName("GB18030");
        return new String(bytes,charset).replace("\ufeff","");
    }
}
