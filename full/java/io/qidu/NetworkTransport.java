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

/** GET-only transport. Each hop resolves once and pins only vetted addresses. */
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
        return !(e instanceof Source.Invalid||e instanceof UnknownHostException||e instanceof SSLException
            ||e instanceof java.net.ProtocolException||Thread.currentThread().isInterrupted())
            &&(e instanceof SocketException||e instanceof SocketTimeoutException||e instanceof EOFException);
    }
    static <T>T get(OkHttpClient base,HttpUrl initial,Repository trace,Reader<T> reader)throws Exception{
        HttpUrl url=initial;
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(90);
        for(int hop=0;;hop++){
            for(int attempt=0;;attempt++){
                checkCancelled();
                if(System.nanoTime()>=deadline)throw new SocketTimeoutException("请求总时限已到");
                List<InetAddress> addresses=trace.lookup(url.host());
                final String host=url.host();
                // No pooled connection can bypass this hop's fresh address validation.
                OkHttpClient http=base.newBuilder().dns(h->{
                    if(!host.equals(h))throw new UnknownHostException("目标域名改变");
                    return addresses;
                }).eventListener(trace).connectionPool(new ConnectionPool(0,1,TimeUnit.SECONDS))
                    .callTimeout(Math.max(1,Math.min(base.callTimeoutMillis(),TimeUnit.NANOSECONDS.toMillis(deadline-System.nanoTime()))),TimeUnit.MILLISECONDS)
                    .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build();
                Request request=new Request.Builder().url(url).header("User-Agent","Mozilla/5.0 (Android) QiduReader/0.4")
                    .header("Referer",initial.newBuilder().encodedPath("/").query(null).fragment(null).build().toString()).build();
                Call call=http.newCall(request);Source.CallGroup group=Source.currentGroup();if(group!=null)group.add(call);
                try(Response response=call.execute()){
                    if(response.isRedirect()){
                        url=Repository.redirect(url,response.header("Location"),hop);
                        trace.note("重定向 "+redacted(url.toString()));break;
                    }
                    if(!response.isSuccessful()||response.body()==null)throw new Source.Invalid(Source.httpError(response.code()));
                    trace.parsing();
                    return reader.read(response);
                }catch(IOException e){
                    if(call.isCanceled()||group!=null&&group.handlesRetries()||attempt>=2||!retryable(e))throw e;
                    trace.note("警告 瞬时连接失败，重新建立连接 "+(attempt+1)+"/2");
                    try{Thread.sleep(250L<<attempt);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new InterruptedIOException("已取消");}
                }finally{if(group!=null)group.remove(call);http.connectionPool().evictAll();}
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
