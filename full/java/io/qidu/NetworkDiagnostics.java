// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.*;
import okhttp3.*;

/** Bounded public-IP-only diagnostics. SNI and hostname verification remain enabled. */
final class NetworkDiagnostics {
    static final int MAX_PER_FAMILY=4, TCP_TIMEOUT_MS=3000, TLS_TIMEOUT_MS=3500;
    enum Mode {
        DNS("DNS 测试"),IPV4("IPv4 测试"),IPV6("IPv6 测试"),TCP("TCP 测试"),TLS("TLS 测试"),
        TLS12("TLS 1.2 测试"),TLS13("TLS 1.3 测试"),HTTPS("HTTPS 测试"),REPOSITORY("书源仓库测试"),FULL("完整网络诊断");
        final String label;Mode(String label){this.label=label;}
    }
    interface Probe {
        void tcp(StringBuilder out,InetAddress address,Family family);
        void tls(StringBuilder out,String host,InetAddress address,Family family);
        default void tlsVersion(StringBuilder out,String host,InetAddress address,Family family,String version){tls(out,host,address,family);}
        void https(StringBuilder out,HttpUrl url,InetAddress address,Family family,boolean repository);
    }
    private static final Probe PROBE=new Probe(){
        public void tcp(StringBuilder out,InetAddress address,Family family){NetworkDiagnostics.tcp(out,address,family);}
        public void tls(StringBuilder out,String host,InetAddress address,Family family){NetworkDiagnostics.tls(out,host,address,family);}
        public void tlsVersion(StringBuilder out,String host,InetAddress address,Family family,String version){NetworkDiagnostics.tls(out,host,address,family,null,version);}
        public void https(StringBuilder out,HttpUrl url,InetAddress address,Family family,boolean repository){NetworkDiagnostics.https(out,url,address,family,repository);}
    };
    private NetworkDiagnostics(){}
    private static String explainProbe(Exception error,String stage,NetworkRoute route){
        if(route!=null)try{route.check();}catch(NetworkRoute.Changed changed){return Repository.explain(changed);}
        Source.CallGroup group=Source.currentGroup();
        if(Thread.currentThread().isInterrupted()||group!=null&&group.isCancelled())return "请求已取消。";
        return stage.equals("TLS 握手")?TlsFailures.handshake(error):Repository.explain(error);
    }
    private static final class ProbeSocket implements Closeable {
        final Socket socket;final NetworkRoute route;final Source.CallGroup group;
        ProbeSocket(NetworkRoute route)throws IOException{
            this.route=route;group=Source.currentGroup();NetworkTransport.checkCancelled();
            socket=route==null?new Socket():route.sockets().createSocket();
            try{if(group!=null)group.add(socket);if(route!=null)route.track(socket);NetworkTransport.checkCancelled();}
            catch(IOException|RuntimeException error){close();throw error;}
        }
        public void close()throws IOException{if(group!=null)group.remove(socket);if(route!=null)route.untrack(socket);socket.close();}
    }
    static int status(String report){
        for(String line:report.split("\\r?\\n")){
            if(line.contains("失败：")||line.contains("失败阶段")||line.startsWith("安全拦截：")
                ||line.matches("IPv[46](?:-mapped IPv6)? .* 安全拦截.*")||line.matches("HTTP (?:[45][0-9]{2}.*|请求失败.*)"))return 2;
        }
        return report.contains("警告")||report.contains("没有可测试")?1:0;
    }
    static String run(String raw)throws IOException{return run(raw,Dns.SYSTEM);}
    static String run(String raw,Mode mode)throws IOException{return run(raw,Dns.SYSTEM,mode,PROBE);}
    static String run(String raw,Mode mode,android.net.ConnectivityManager manager)throws IOException{
        NetworkRoute route=NetworkRoute.capture(manager);
        Probe bound=new Probe(){
            public void tcp(StringBuilder out,InetAddress address,Family family){NetworkDiagnostics.tcp(out,address,family,route);}
            public void tls(StringBuilder out,String host,InetAddress address,Family family){NetworkDiagnostics.tls(out,host,address,family,route);}
            public void tlsVersion(StringBuilder out,String host,InetAddress address,Family family,String version){NetworkDiagnostics.tls(out,host,address,family,route,version);}
            public void https(StringBuilder out,HttpUrl url,InetAddress address,Family family,boolean repository){NetworkDiagnostics.https(out,url,address,family,repository,route);}
        };
        return route.describe()+run(raw,route.dns(),mode,bound);
    }
    static String run(String raw,Dns resolver)throws IOException{return run(raw,resolver,Mode.FULL,PROBE);}
    static String run(String raw,Dns resolver,Mode mode,Probe probe)throws IOException{
        long started=System.nanoTime();
        String result=inspect(raw,resolver,mode,probe);
        return result+"请求总耗时 "+TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started)+" ms\n";
    }
    private static String inspect(String raw,Dns resolver,Mode mode,Probe probe)throws IOException{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(90);
        StringBuilder out=new StringBuilder();
        out.append("测试项目 ").append(mode.label).append("\n请求 URL ").append(NetworkTransport.redacted(raw)).append("\n系统默认网络路由（可能经过 VPN）· 系统 DNS · 仅允许经过校验的公网 HTTPS\n");
        out.append("独立诊断：每个地址只测试一次，自动重试 0 次；不修改业务地址健康状态。\n");
        HttpUrl url=Repository.address(raw);
        out.append(TlsPolicy.describe(Source.client,url.host()));
        out.append("TLS 分项只检测握手，不发送 HTTP；HTTPS 测试使用业务客户端的平台扩展与 HTTP/1.1。分项结果不自动修改业务 TLS 策略。\n");
        Repository checkedDns=new Repository(resolver);
        List<InetAddress> safe;
            try{safe=checkedDns.lookup(url.host());}
            catch(UnknownHostException e){
                out.append(checkedDns.diagnosticTrace());
                out.append("DNS 失败：").append(Repository.explain(e)).append(" [")
                    .append(e.getClass().getSimpleName()).append("]\n");
                return out.toString();
            }
            out.append(checkedDns.diagnosticTrace());
            if(mode==Mode.DNS)return out.toString();
            EnumMap<Family,List<InetAddress>> grouped=new EnumMap<>(Family.class);
            grouped.put(Family.IPV4,new ArrayList<>());grouped.put(Family.IPV6,new ArrayList<>());
            for(InetAddress ip:safe)grouped.get(ip.getAddress().length==4?Family.IPV4:Family.IPV6).add(ip);
            if(grouped.get(Family.IPV4).isEmpty())out.append("IPv4 DNS 没有可测试的公网地址\n");
            if(grouped.get(Family.IPV6).isEmpty())out.append("IPv6 DNS 没有可测试的公网地址\n");
            for(Family family:Family.values()){
                if(mode==Mode.IPV4&&family!=Family.IPV4||mode==Mode.IPV6&&family!=Family.IPV6)continue;
                List<InetAddress> ips=grouped.get(family);
                if(ips.isEmpty())continue;
                int count=Math.min(MAX_PER_FAMILY,ips.size());
                for(int i=0;i<count;i++){
                    NetworkTransport.checkCancelled();
                    if(System.nanoTime()>=deadline){out.append("警告 诊断已达到总时限，剩余地址未测试\n");return out.toString();}
                    InetAddress address=ips.get(i);
                    out.append("测试实际 IP ").append(address.getHostAddress()).append(" · ").append(family.label).append(" · ").append(i+1).append('/').append(count).append('\n');
                    boolean all=mode==Mode.FULL||mode==Mode.IPV4||mode==Mode.IPV6;
                    if(all||mode==Mode.TCP)probe.tcp(out,address,family);
                    NetworkTransport.checkCancelled();
                    if(all||mode==Mode.TLS)probe.tls(out,url.host(),address,family);
                    if(mode==Mode.TLS12||mode==Mode.TLS13)probe.tlsVersion(out,url.host(),address,family,mode==Mode.TLS12?"TLSv1.2":"TLSv1.3");
                    NetworkTransport.checkCancelled();
                    if(all||mode==Mode.HTTPS||mode==Mode.REPOSITORY)probe.https(out,url,address,family,mode==Mode.REPOSITORY);
                }
                if(ips.size()>count)out.append(family.label).append(" 其余 ").append(ips.size()-count).append(" 个地址未逐个测试\n");
            }
        return out.toString();
    }
    enum Family{
        IPV4("IPv4"),IPV6("IPv6");
        final String label;Family(String s){label=s;}
    }
    static void tcp(StringBuilder out,InetAddress address,Family family){
        tcp(out,address,family,null);
    }
    private static void tcp(StringBuilder out,InetAddress address,Family family,NetworkRoute route){
        long start=System.nanoTime();
        try(ProbeSocket probe=new ProbeSocket(route)){
            Socket socket=probe.socket;
            if(route!=null)route.check();
            if(!Source.allowed(address))throw new Repository.Blocked();
            socket.connect(new InetSocketAddress(address,443),TCP_TIMEOUT_MS);
            if(route!=null)route.check();
            out.append(family.label).append(" TCP ").append(address.getHostAddress()).append(" 成功 ")
                .append(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start)).append(" ms\n");
        }catch(IOException e){out.append(family.label).append(" TCP ").append(address.getHostAddress()).append(" 失败：")
            .append(explainProbe(e,"TCP 连接",route)).append(" 耗时 ").append(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start)).append(" ms\n");}
    }
    static void tls(StringBuilder out,String host,InetAddress address,Family family){
        tls(out,host,address,family,null);
    }
    private static void tls(StringBuilder out,String host,InetAddress address,Family family,NetworkRoute route){
        tls(out,host,address,family,route,null);
    }
    private static void tls(StringBuilder out,String host,InetAddress address,Family family,NetworkRoute route,String version){
        long start=System.nanoTime();
        String stage="TCP 连接";
        try(ProbeSocket probe=new ProbeSocket(route)){
            Socket socket=probe.socket;
            if(route!=null)route.check();
            if(!Source.allowed(address))throw new Repository.Blocked();
            socket.connect(new InetSocketAddress(address,443),TCP_TIMEOUT_MS);
            socket.setSoTimeout(TLS_TIMEOUT_MS);
            stage="TLS 握手";
            SSLSocket tls=(SSLSocket)Source.client.sslSocketFactory().createSocket(socket,host,443,true);
            try{
                TlsPolicy.configure(tls,host,version);
                out.append("TLS 本次提供版本 ").append(Arrays.toString(tls.getEnabledProtocols())).append("；SNI ").append(host).append("；密码套件数 ").append(tls.getEnabledCipherSuites().length).append('\n');
                tls.setSoTimeout(TLS_TIMEOUT_MS);tls.startHandshake();
                if(!Source.client.hostnameVerifier().verify(host,tls.getSession()))throw new SSLPeerUnverifiedException("Hostname not verified");
                if(route!=null)route.check();
                out.append(family.label).append(" TLS ").append(address.getHostAddress()).append(' ').append(tls.getSession().getProtocol()).append(" ")
                    .append(tls.getSession().getCipherSuite()).append(" 成功 ")
                    .append(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start)).append(" ms\n");
            }finally{tls.close();}
        }catch(IOException|RuntimeException e){out.append(family.label).append(" TLS ").append(address.getHostAddress()).append(" 失败：")
            .append("失败阶段 ").append(stage).append(' ').append(explainProbe(e,stage,route)).append(" 耗时 ").append(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start)).append(" ms\n");}
    }
    static String parseJson(String body)throws Exception{
        RuleStream.Result parsed=RuleStream.read(new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
        return parsed.total+" 条，兼容 "+parsed.good.size()+" 条";
    }
    static void https(StringBuilder out,HttpUrl url,InetAddress address,Family family){
        https(out,url,address,family,false);
    }
    static void https(StringBuilder out,HttpUrl url,InetAddress address,Family family,boolean repository){
        https(out,url,address,family,repository,null);
    }
    private static void https(StringBuilder out,HttpUrl url,InetAddress address,Family family,boolean repository,NetworkRoute route){
        if(!Source.allowed(address)){out.append("安全拦截：非公网目标\n");return;}
        Repository trace=new Repository(host->Collections.singletonList(address));
        OkHttpClient client=Source.client.newBuilder()
            .dns(host->{if(host.equals(url.host()))return Collections.singletonList(address);throw new UnknownHostException("诊断目标改变");})
            .connectionPool(new ConnectionPool(0,1,TimeUnit.SECONDS))
            .eventListener(trace).followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(TCP_TIMEOUT_MS,TimeUnit.MILLISECONDS).readTimeout(6,TimeUnit.SECONDS)
            .callTimeout(9,TimeUnit.SECONDS).build();
        if(route!=null)client=route.apply(client);
        Request request=new Request.Builder().url(url).header("User-Agent","QiduReader/0.4 network-diagnostic").build();
        Call call=client.newCall(request);Source.CallGroup group=Source.currentGroup();if(group!=null)group.add(call);
        long started=System.nanoTime();
        try{
          if(route!=null)route.check();
          try(Response response=route==null?call.execute():route.execute(call)){
            if(route!=null)route.check();
            out.append(family.label).append(" HTTPS HTTP ").append(response.code()).append(" 实际 IP ").append(address.getHostAddress()).append('\n');
            if(response.isRedirect()){out.append("警告 HTTP 重定向：请使用最终同域 HTTPS 地址重测\n");return;}
            if(!response.isSuccessful()||response.body()==null){out.append(Source.httpError(response.code())).append('\n');return;}
            try{
                if(repository){
                    RuleStream.Result parsed=RuleStream.read(response.body().byteStream());
                    if(route!=null)route.check();
                    out.append(family.label).append(" JSON 书源仓库下载和解析成功：").append(parsed.total).append(" 条，兼容 ").append(parsed.good.size()).append(" 条\n");
                }else{
                    int received=0;byte[] bytes=new byte[4096];
                    try(InputStream input=response.body().byteStream()){
                        for(int count;received<65536&&(count=input.read(bytes,0,Math.min(bytes.length,65536-received)))!=-1;)received+=count;
                    }
                    if(route!=null)route.check();
                    out.append(family.label).append(" HTTPS 传输成功；已接收 ").append(received).append(" 字节（最多检查 64 KiB）。本项不检查书源规则，仓库兼容性请使用书源仓库测试\n");
                }
            }catch(IOException e){
                out.append(family.label).append(" 失败阶段 ").append(trace.failureStage()).append("：").append(Repository.explain(e)).append('\n');
            }catch(Exception e){out.append(family.label).append(" 内容解析失败：JSON 格式错误\n");}
          }
        }catch(IOException|RuntimeException e){
            out.append(family.label).append(" HTTPS 失败阶段 ").append(trace.failureStage()).append("：").append(trace.explainFailure(e)).append('\n');
        }finally{out.append(family.label).append(" HTTPS 耗时 ").append(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started)).append(" ms\n");if(route!=null)route.untrack(call);if(group!=null)group.remove(call);client.connectionPool().evictAll();}
    }
}
