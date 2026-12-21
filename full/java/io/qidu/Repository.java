// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;
import okhttp3.*;

/** One in-memory diagnostic per import. Never send URLs, tokens or DNS results to logcat. */
final class Repository extends okhttp3.EventListener {
    private static final ExecutorService resolver=new ThreadPoolExecutor(0,3,20,TimeUnit.SECONDS,
        new SynchronousQueue<>(),r->{Thread t=new Thread(r,"repository-dns");t.setDaemon(true);return t;});
    static final class Blocked extends UnknownHostException {
        Blocked(){super("所有地址均被公网安全策略拦截");}
    }
    static final class DnsTimeout extends UnknownHostException {
        DnsTimeout(){super("DNS 解析超时");}
    }
    static final class Failure extends IOException {
        final String details;
        Failure(String message,String details,Exception cause){super(message,cause);this.details=details;}
    }
    private final StringBuilder trace=new StringBuilder();
    private final Dns dns;
    private final android.net.ConnectivityManager connectivity;
    Repository(){this(Dns.SYSTEM);}
    Repository(Dns dns){this(dns,null);}
    Repository(Dns dns,android.net.ConnectivityManager connectivity){this.dns=dns;this.connectivity=connectivity;}
    @Override public void connectStart(Call call,InetSocketAddress addr,Proxy proxy){
        trace.append("连接 ").append(addr.getAddress().getHostAddress()).append('\n');
    }
    @Override public void responseHeadersEnd(Call call,Response response){
        trace.append("HTTP ").append(response.code()).append('\n');
    }
    @Override public void secureConnectEnd(Call call,Handshake hs){
        if(hs!=null)trace.append("TLS ").append(hs.tlsVersion()).append('\n');
    }
    String diagnosticTrace(){return trace.toString();}
    static List<InetAddress> filter(List<InetAddress> answers,StringBuilder log)throws UnknownHostException{
        if(answers==null||answers.isEmpty())throw new UnknownHostException("DNS 未返回地址");
        Set<InetAddress> safe=new LinkedHashSet<>();
        for(InetAddress ip:answers){
            byte[] b=ip.getAddress();
            if(Source.mapped(b))ip=InetAddress.getByAddress(Arrays.copyOfRange(b,12,16));
            boolean ok=Source.allowed(ip);
            if(log!=null)log.append(Source.mapped(b)?"IPv4-mapped IPv6 ":b.length==4?"IPv4 ":"IPv6 ")
                .append(ip.getHostAddress()).append(ok?" 公网允许\n":" 安全拦截\n");
            if(ok)safe.add(ip);
        }
        if(safe.isEmpty())throw new Blocked();
        return new ArrayList<>(safe);
    }
    List<InetAddress> lookup(String host)throws UnknownHostException{
        long start=System.nanoTime();
        Future<List<InetAddress>> job=null;
        trace.append("DNS ").append(host).append('\n');
        try{
            job=resolver.submit(()->dns.lookup(host));
            return filter(job.get(8,TimeUnit.SECONDS),trace);
        }catch(TimeoutException|RejectedExecutionException e){throw new DnsTimeout();}
        catch(InterruptedException e){Thread.currentThread().interrupt();throw new UnknownHostException("已取消");}
        catch(ExecutionException e){
            Throwable cause=e.getCause();
            if(cause instanceof SocketTimeoutException)throw new DnsTimeout();
            if(cause instanceof UnknownHostException)throw (UnknownHostException)cause;
            throw (UnknownHostException)new UnknownHostException("系统解析失败").initCause(cause);
        }finally{
            if(job!=null&&!job.isDone())job.cancel(true);
            trace.append("DNS 耗时 ").append((System.nanoTime()-start)/1000000).append(" ms\n");
        }
    }
    static String explain(Exception e){
        if(e instanceof Failure)return e.getMessage();
        if(e instanceof Blocked)return "目标 DNS 地址均属于私有、环回、链路本地或保留范围，已由安全策略（SSRF 防护）拦截。请确认域名解析结果为合法公网地址。";
        if(e instanceof DnsTimeout)return "DNS 解析超时，请检查网络或私人 DNS 设置。";
        if(e instanceof UnknownHostException)return "DNS 解析失败，请检查域名、网络和私人 DNS 设置。";
        if(e instanceof SSLPeerUnverifiedException||e instanceof SSLHandshakeException)return "TLS 握手或证书验证失败，请核对域名和设备时间。";
        if(e instanceof SSLException)return "TLS 安全连接失败。";
        if(e instanceof InterruptedIOException)return "网络连接或读取超时，请稍后重试。";
        if(e instanceof SocketException&&hasResetMessage(e))return "TCP 连接收到 Connection reset，连接在 HTTP/TLS 响应前被重置。可重试或更换网络路径，安全校验仍保持启用。";
        if(e instanceof ConnectException)return "TCP 连接失败，尚未收到 HTTP 响应。请检查目标服务或网络路由。";
        if(e instanceof NoRouteToHostException)return "TCP 网络路由不可达（网络不可达），尚未建立 TLS。";
        if(e instanceof SocketException)return "TCP 连接失败："+safeMessage(e)+"。";

        if(e instanceof Source.Invalid)return e.getMessage();
        if(e instanceof org.json.JSONException)return "仓库 JSON 格式错误。";
        return "无法读取数据，请检查网络、服务器状态或文件。";
    }
    private static boolean hasResetMessage(Throwable e){
        for(Throwable t=e;t!=null;t=t.getCause()){
            String m=t.getMessage();if(m!=null&&m.toLowerCase(Locale.ROOT).contains("connection reset"))return true;
        }
        return false;
    }
    private static String safeMessage(Throwable e){
        String m=e.getMessage();return m==null||m.isEmpty()?"SocketException":m.substring(0,Math.min(180,m.length()));
    }
    static HttpUrl address(String raw)throws Source.Invalid{
        try{return Source.url(raw,null);}
        catch(Source.Invalid e){throw new Source.Invalid("仓库地址无效，请填写 HTTPS JSON 直链（443 端口，无账号密码）。");}
    }
    static HttpUrl redirect(HttpUrl url,String location,int hop)throws Source.Invalid{
        if(hop>=3||location==null||location.trim().isEmpty()||location.contains("\\"))throw new Source.Invalid("HTTP 重定向次数过多或地址无效");
        HttpUrl next=url.resolve(location);
        if(next==null)throw new Source.Invalid("HTTP 重定向地址无效");
        try{return Source.url(next.toString(),url.host());}
        catch(Source.Invalid e){throw new Source.Invalid("已拦截跨域或不安全的 HTTP 重定向，请使用最终 HTTPS JSON 直链。");}
    }
    RuleStream.Result load(String raw)throws Failure{
        trace.append("原始 URL ").append(raw).append("\n直连 · 系统 DNS · 仅允许公网 HTTPS\n");
        try{
            HttpUrl url=address(raw);
            if(connectivity!=null&&connectivity.getActiveNetwork()==null)
                throw new Source.Invalid("网络已断开，请连接 Wi-Fi 或移动网络后重试。");
            for(int hop=0;;hop++){
                // Keep hostname/SNI, pin the vetted route list in OkHttp and isolate each hop's pool.
                OkHttpClient client=Source.client.newBuilder().dns(this::lookup).eventListener(this)
                    .connectionPool(new ConnectionPool(0,1,TimeUnit.SECONDS))
                    .retryOnConnectionFailure(true).connectTimeout(5,TimeUnit.SECONDS)
                    .readTimeout(25,TimeUnit.SECONDS).callTimeout(240,TimeUnit.SECONDS).build();
                Call call=client.newCall(new Request.Builder().url(url).header("User-Agent","QiduReader/0.4").build());
                Source.CallGroup group=Source.currentGroup();
                if(group!=null)group.add(call);
                try(Response r=call.execute()){
                    if(r.isRedirect()){
                        url=redirect(url,r.header("Location"),hop);
                        trace.append("重定向 ").append(url).append('\n');
                        continue;
                    }
                    if(!r.isSuccessful()||r.body()==null)throw new Source.Invalid(Source.httpError(r.code()));
                    return RuleStream.read(r.body().byteStream());
                }finally{if(group!=null)group.remove(call);}
            }
        }catch(Exception e){
            String message=explain(e);
            if(e instanceof UnknownHostException&&!(e instanceof Blocked)&&connectivity!=null&&connectivity.getActiveNetwork()==null)
                message="网络已断开，请恢复连接后重试。";
            if(trace.indexOf("DNS 耗时 ")<0)trace.append("DNS 未执行\n");
            if(trace.indexOf("\nHTTP ")<0)trace.append("HTTP 未收到响应\n");
            if(trace.indexOf("\nTLS ")<0)trace.append("TLS 未建立\n");
            trace.append("失败原因 ").append(message).append('\n');
            for(Throwable t=e;t!=null;t=t.getCause())trace.append(t.getClass().getSimpleName()).append(" ").append(t.getMessage()).append('\n');
            throw new Failure(message,trace.toString(),e);
        }
    }
}
