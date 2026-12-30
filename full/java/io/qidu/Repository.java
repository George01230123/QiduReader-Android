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
    private static final ExecutorService resolver=new ThreadPoolExecutor(3,3,20,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(6),r->{Thread t=new Thread(r,"repository-dns");t.setDaemon(true);return t;});
    static { ((ThreadPoolExecutor)resolver).allowCoreThreadTimeOut(true); }
    static final class Blocked extends UnknownHostException {
        final List<String> addresses;
        final boolean benchmarkAddress;
        final int count;
        Blocked(){this(Collections.emptyList(),false,0);}
        Blocked(List<String> addresses,boolean benchmarkAddress,int count){
            super("所有地址均被公网安全策略拦截");
            this.addresses=Collections.unmodifiableList(new ArrayList<>(addresses));
            this.benchmarkAddress=benchmarkAddress;this.count=count;
        }
    }
    static final class DnsTimeout extends UnknownHostException {
        DnsTimeout(){super("DNS 解析超时");}
    }
    static final class Failure extends IOException {
        final String details;
        Failure(String message,String details,Exception cause){super(message,cause);this.details=details;}
    }
    private final StringBuilder trace=new StringBuilder();
    private String stage="DNS";
    private long tlsStarted;
    void note(String line){trace.append(line).append('\n');}
    String failureStage(){return stage;}
    String explainFailure(Exception error){
        if(error instanceof NetworkRoute.Changed||error instanceof InterruptedIOException&&"已取消".equals(error.getMessage()))return explain(error);
        if(stage.equals("TLS 握手"))return TlsFailures.handshake(error);
        return explain(error);
    }
    static String details(Exception error){
        if(error instanceof Failure)return ((Failure)error).details;
        for(Throwable extra:error.getSuppressed())if(extra instanceof Failure)return ((Failure)extra).details;
        return "";
    }
    void parsing(){stage="内容解析";note("阶段 内容解析");}
    private final Dns dns;
    private final android.net.ConnectivityManager connectivity;
    Repository(){this(Dns.SYSTEM);}
    Repository(Dns dns){this(dns,null);}
    Repository(Dns dns,android.net.ConnectivityManager connectivity){this.dns=dns;this.connectivity=connectivity;}
    @Override public void connectStart(Call call,InetSocketAddress addr,Proxy proxy){
        stage="TCP 连接";
        trace.append("连接 ").append(addr.getAddress().getHostAddress()).append('\n');
    }
    @Override public void responseHeadersEnd(Call call,Response response){
        stage="HTTP 响应正文";
        trace.append("HTTP ").append(response.code()).append('\n');
    }
    @Override public void secureConnectEnd(Call call,Handshake hs){
        if(hs!=null){
            note("TLS "+hs.tlsVersion()+" · 密码套件 "+hs.cipherSuite().javaName());
            note("TLS 握手耗时 "+TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-tlsStarted)+" ms；证书链与域名校验已通过");
            List<java.security.cert.Certificate> certificates=hs.peerCertificates();
            note("证书链长度 "+certificates.size());
            if(!certificates.isEmpty()&&certificates.get(0) instanceof java.security.cert.X509Certificate){
                java.security.cert.X509Certificate leaf=(java.security.cert.X509Certificate)certificates.get(0);
                note("服务器证书有效期 "+leaf.getNotBefore().toInstant()+" 至 "+leaf.getNotAfter().toInstant());
            }
        }
    }
    @Override public void secureConnectStart(Call call){tlsStarted=System.nanoTime();stage="TLS 握手";note("TCP 连接成功，开始 TLS 握手");note("阶段 TLS 握手");}
    @Override public void connectEnd(Call call,InetSocketAddress addr,Proxy proxy,Protocol protocol){stage="HTTP 请求";note("TCP 连接成功");}
    @Override public void callFailed(Call call,IOException error){note("失败阶段 "+stage);if(stage.equals("TLS 握手"))note("TLS 握手失败耗时 "+TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-tlsStarted)+" ms");}
    @Override public void responseBodyStart(Call call){stage="HTTP 响应正文";}
    @Override public void responseBodyEnd(Call call,long bytes){stage="内容解析";}
    String diagnosticTrace(){return trace.toString();}
    static List<InetAddress> filter(List<InetAddress> answers,StringBuilder log)throws UnknownHostException{
        if(answers==null||answers.isEmpty())throw new UnknownHostException("DNS 未返回地址");
        Set<InetAddress> safe=new LinkedHashSet<>();
        List<String> blocked=new ArrayList<>();boolean benchmarkAddress=false;int blockedCount=0;
        for(InetAddress ip:answers){
            byte[] b=ip.getAddress();
            if(Source.mapped(b))ip=InetAddress.getByAddress(Arrays.copyOfRange(b,12,16));
            boolean ok=Source.allowed(ip);
            if(log!=null)log.append(Source.mapped(b)?"IPv4-mapped IPv6 ":b.length==4?"IPv4 ":"IPv6 ")
                .append(ip.getHostAddress()).append(ok?" 公网允许\n":" 安全拦截\n");
            if(ok)safe.add(ip);
            else{
                blockedCount++;
                if(blocked.size()<8)blocked.add(ip.getHostAddress());
                byte[] normalized=ip.getAddress();
                if(normalized.length==4&&(normalized[0]&255)==198&&((normalized[1]&255)==18||(normalized[1]&255)==19))benchmarkAddress=true;
            }
        }
        if(safe.isEmpty())throw new Blocked(blocked,benchmarkAddress,blockedCount);
        return new ArrayList<>(safe);
    }
    List<InetAddress> lookup(String host)throws UnknownHostException{
        return lookup(host,dns);
    }
    List<InetAddress> lookup(String host,Dns requestedResolver)throws UnknownHostException{
        stage="DNS";
        long start=System.nanoTime();
        Future<List<InetAddress>> job=null;
        trace.append("DNS ").append(host).append('\n');
        try{
            job=resolver.submit(()->requestedResolver.lookup(host));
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
        String certificate=TlsFailures.certificate(e);if(certificate!=null)return certificate;
        if(e instanceof Failure)return e.getMessage();
        // Source.download retains the original IOException and attaches this request's stage diagnosis.
        // Read only our direct diagnostic record: no recursive traversal of suppressed exceptions.
        for(Throwable extra:e.getSuppressed())if(extra instanceof Failure){
            String message=extra.getMessage();if(message!=null&&!message.trim().isEmpty())return message;
        }
        if(e instanceof NetworkRoute.Changed)return "网络已切换，请重新检测或重试；不会继续使用旧网络的 DNS 地址建立连接。";
        if(e instanceof Blocked){
            Blocked blocked=(Blocked)e;
            String addresses=blocked.addresses.isEmpty()?"": "（"+String.join("、",blocked.addresses)+(blocked.count>blocked.addresses.size()?" 等 "+blocked.count+" 个":"")+"）";
            String reason=blocked.benchmarkAddress?"检测到 198.18.0.0/15 基准测试保留网段，可能来自 VPN Fake-IP 或网络 DNS 映射。请检查 VPN 的 DNS 模式、私人 DNS、Wi-Fi 路由器 DNS 或映射配置。":"请检查私人 DNS、Wi-Fi 路由器 DNS 或网络中的 DNS 映射。";
            return "DNS 解析异常：目标地址均为非公网地址"+addresses+"，已由安全策略（SSRF 防护）拦截。"+reason+"应用不会连接这些地址，也不会跳过地址安全校验。";
        }
        if(e instanceof DnsTimeout)return "DNS 解析超时，请检查网络或私人 DNS 设置。";
        if(e instanceof UnknownHostException)return "DNS 解析失败，请检查域名、网络和私人 DNS 设置。";
        String negotiation=TlsFailures.negotiation(e);if(negotiation!=null)return negotiation;
        if(e instanceof SSLHandshakeException&&hasResetMessage(e))return "TLS 握手阶段连接被重置（Connection reset），请检查站点和当前网络路径，证书验证仍保持开启。";
        if(e instanceof SSLHandshakeException)return "TLS 握手失败，请检查站点的 TLS 配置或网络干扰，证书验证仍保持开启。";
        if(e instanceof SSLException&&hasResetMessage(e))return "TLS 安全连接被重置（Connection reset），具体发生阶段见诊断记录，证书验证仍保持开启。";
        if(e instanceof SSLException)return "TLS 安全连接失败。";
        if(e instanceof InterruptedIOException&&!(e instanceof SocketTimeoutException)&&"已取消".equals(e.getMessage()))return "请求已取消。";
        if(e instanceof InterruptedIOException)return "网络连接或读取超时，请稍后重试。";
        if(e instanceof SocketException&&hasResetMessage(e))return "TCP 连接收到 Connection reset；具体发生阶段见诊断记录。可重新检测或检查站点与 Wi-Fi 网络路径，安全校验仍保持启用。";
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
    RuleStream.Result load(String raw)throws Failure{return load(raw,null);}
    RuleStream.Result load(String raw,RepositoryTransfer.Progress progress)throws Failure{
        trace.append("请求 URL ").append(NetworkTransport.redacted(raw)).append("\n遵循系统网络路由（可能经过 VPN） · 仅允许公网 HTTPS\n");
        try{
            HttpUrl url=address(raw);
            if(connectivity!=null&&connectivity.getActiveNetwork()==null)
                throw new Source.Invalid("网络已断开，请连接 Wi-Fi 或移动网络后重试。");
            NetworkRoute route=NetworkRoute.capture(connectivity);note(route.describe());
            OkHttpClient http=Source.client.newBuilder().connectTimeout(5,TimeUnit.SECONDS)
                .readTimeout(25,TimeUnit.SECONDS).callTimeout(10,TimeUnit.MINUTES)
                .addInterceptor(chain->{
                    Response response=chain.proceed(GitHubRepository.prepare(chain.request()));
                    try{GitHubRepository.check(response);return response;}
                    catch(Source.Invalid limited){response.close();throw limited;}
                }).build();
            note("仓库总时限 10 分钟；连续读取等待 25 秒；正文与 JSON 大小限制保持启用");
            return NetworkTransport.get(http,url,this,response->{
                try(RepositoryTransfer input=new RepositoryTransfer(response.body().byteStream(),response.body().contentLength(),progress)){
                    try{
                        RuleStream.Result result=RuleStream.read(input);
                        result.transferredBytes=input.received();result.transferMillis=input.elapsedMillis();
                        note("完整读取 "+result.transferredBytes+" 字节，耗时 "+result.transferMillis+" ms；JSON 校验 "+result.total+" 条，兼容 "+result.good.size()+" 条");
                        return result;
                    }catch(Exception error){note("本次正文已读取 "+input.received()+" 字节，耗时 "+input.elapsedMillis()+" ms；未导入部分结果");throw error;}
                }
            },route,600000);
        }catch(Exception e){
            String message=explainFailure(e);
            if(e instanceof UnknownHostException&&!(e instanceof Blocked)&&connectivity!=null&&connectivity.getActiveNetwork()==null)
                message="网络已断开，请恢复连接后重试。";
            if(trace.indexOf("DNS 耗时 ")<0)trace.append("DNS 未执行\n");
            if(trace.indexOf("\nHTTP ")<0)trace.append("HTTP 未收到响应\n");
            if(trace.indexOf("\nTLS ")<0)trace.append("TLS 未建立\n");
            trace.append("失败原因 ").append(message).append('\n');
            for(Throwable t=e;t!=null;t=t.getCause())trace.append(t.getClass().getSimpleName()).append('\n');
            throw new Failure(message,trace.toString(),e);
        }
    }
}
