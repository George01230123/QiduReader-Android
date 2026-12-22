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
    private NetworkDiagnostics(){}
    static String run(String raw)throws IOException{return run(raw,Dns.SYSTEM);}
    static String run(String raw,Dns resolver)throws IOException{
        long started=System.nanoTime();
        String result=inspect(raw,resolver);
        return result+"请求总耗时 "+TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started)+" ms\n";
    }
    private static String inspect(String raw,Dns resolver)throws IOException{
        StringBuilder out=new StringBuilder();
        out.append("请求 URL ").append(NetworkTransport.redacted(raw)).append("\n直连 · 系统 DNS · 仅允许经过校验的公网 HTTPS\n");
        HttpUrl url=Repository.address(raw);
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
            EnumMap<Family,List<InetAddress>> grouped=new EnumMap<>(Family.class);
            grouped.put(Family.IPV4,new ArrayList<>());grouped.put(Family.IPV6,new ArrayList<>());
            for(InetAddress ip:safe)grouped.get(ip.getAddress().length==4?Family.IPV4:Family.IPV6).add(ip);
            if(grouped.get(Family.IPV4).isEmpty())out.append("IPv4 DNS 没有可测试的公网地址\n");
            if(grouped.get(Family.IPV6).isEmpty())out.append("IPv6 DNS 没有可测试的公网地址\n");
            for(Family family:Family.values()){
                List<InetAddress> ips=grouped.get(family);
                if(ips.isEmpty())continue;
                int count=Math.min(MAX_PER_FAMILY,ips.size());
                for(int i=0;i<count;i++){NetworkTransport.checkCancelled();tcp(out,ips.get(i),family);}
                if(ips.size()>count)out.append(family.label).append(" 其余 ").append(ips.size()-count).append(" 个地址未逐个测试\n");
                NetworkTransport.checkCancelled();tls(out,url.host(),ips.get(0),family);
                NetworkTransport.checkCancelled();
                https(out,url,ips.get(0),family);
            }
        return out.toString();
    }
    enum Family{
        IPV4("IPv4"),IPV6("IPv6");
        final String label;Family(String s){label=s;}
    }
    static void tcp(StringBuilder out,InetAddress address,Family family){
        long start=System.nanoTime();
        try(Socket socket=new Socket()){
            socket.connect(new InetSocketAddress(address,443),TCP_TIMEOUT_MS);
            out.append(family.label).append(" TCP ").append(address.getHostAddress()).append(" 成功 ")
                .append(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start)).append(" ms\n");
        }catch(IOException e){out.append(family.label).append(" TCP ").append(address.getHostAddress()).append(" 失败：")
            .append(Repository.explain(e)).append('\n');}
    }
    static void tls(StringBuilder out,String host,InetAddress address,Family family){
        long start=System.nanoTime();
        try(Socket socket=new Socket()){
            socket.connect(new InetSocketAddress(address,443),TCP_TIMEOUT_MS);
            socket.setSoTimeout(TLS_TIMEOUT_MS);
            SSLSocket tls=(SSLSocket)((SSLSocketFactory)SSLSocketFactory.getDefault()).createSocket(socket,host,443,true);
            try{
                SSLParameters parameters=tls.getSSLParameters();
                parameters.setEndpointIdentificationAlgorithm("HTTPS");
                parameters.setServerNames(Collections.singletonList(new SNIHostName(host)));
                tls.setSSLParameters(parameters);tls.setSoTimeout(TLS_TIMEOUT_MS);tls.startHandshake();
                out.append(family.label).append(" TLS ").append(tls.getSession().getProtocol()).append(" ")
                    .append(tls.getSession().getCipherSuite()).append(" 成功 ")
                    .append(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start)).append(" ms\n");
            }finally{tls.close();}
        }catch(IOException|RuntimeException e){out.append(family.label).append(" TLS 失败：")
            .append(Repository.explain(e)).append('\n');}
    }
    static String parseJson(String body)throws Exception{
        RuleStream.Result parsed=RuleStream.read(new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
        return parsed.total+" 条，兼容 "+parsed.good.size()+" 条";
    }
    static void https(StringBuilder out,HttpUrl url,InetAddress address,Family family){
        Repository trace=new Repository(host->Collections.singletonList(address));
        OkHttpClient client=Source.client.newBuilder()
            .dns(host->{if(host.equals(url.host()))return Collections.singletonList(address);throw new UnknownHostException("诊断目标改变");})
            .connectionPool(new ConnectionPool(0,1,TimeUnit.SECONDS))
            .eventListener(trace).followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(TCP_TIMEOUT_MS,TimeUnit.MILLISECONDS).readTimeout(6,TimeUnit.SECONDS)
            .callTimeout(9,TimeUnit.SECONDS).build();
        Request request=new Request.Builder().url(url).header("User-Agent","QiduReader/0.4 network-diagnostic").build();
        Call call=client.newCall(request);Source.CallGroup group=Source.currentGroup();if(group!=null)group.add(call);
        long started=System.nanoTime();
        try(Response response=call.execute()){
            out.append(family.label).append(" HTTPS HTTP ").append(response.code()).append('\n');
            if(response.isRedirect()){out.append("警告 HTTP 重定向：请使用最终同域 HTTPS 地址重测\n");return;}
            if(!response.isSuccessful()||response.body()==null){out.append(Source.httpError(response.code())).append('\n');return;}
            try{
                String body=NetworkTransport.text(response,RuleStream.MAX_BYTES);
                String type=response.header("Content-Type","").toLowerCase(Locale.ROOT);
                if(type.contains("json")||url.encodedPath().endsWith(".json"))
                    out.append(family.label).append(" JSON 下载和解析成功：").append(parseJson(body)).append('\n');
                else out.append(family.label).append(" 页面下载成功；HTML/正文已收到，书源规则需单独检测\n");
            }catch(IOException e){
                out.append(family.label).append(" 失败阶段 ").append(trace.failureStage()).append("：").append(Repository.explain(e)).append('\n');
            }catch(Exception e){out.append(family.label).append(" 内容解析失败：JSON 格式错误\n");}
        }catch(IOException|RuntimeException e){
            out.append(family.label).append(" HTTPS 失败阶段 ").append(trace.failureStage()).append("：").append(Repository.explain(e)).append('\n');
        }finally{out.append(family.label).append(" HTTPS 耗时 ").append(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started)).append(" ms\n");if(group!=null)group.remove(call);client.connectionPool().evictAll();}
    }
}
