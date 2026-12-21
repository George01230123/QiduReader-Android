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
        StringBuilder out=new StringBuilder();
        out.append("原始 URL ").append(raw).append("\n直连 · 系统 DNS · 仅允许经过校验的公网 HTTPS\n");
        HttpUrl url=Repository.address(raw);
        Repository checkedDns=new Repository(resolver);
        List<InetAddress> safe;
            try{safe=checkedDns.lookup(url.host());}
            catch(UnknownHostException e){
                out.append(checkedDns.diagnosticTrace());
                out.append("DNS 失败：").append(Repository.explain(e)).append(" [")
                    .append(e.getClass().getSimpleName()).append(": ").append(e.getMessage()).append("]\n");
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
                for(int i=0;i<count;i++)tcp(out,ips.get(i),family);
                if(ips.size()>count)out.append(family.label).append(" 其余 ").append(ips.size()-count).append(" 个地址未逐个测试\n");
                tls(out,url.host(),ips.get(0),family);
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
        OkHttpClient client=Source.client.newBuilder()
            .dns(host->{if(host.equals(url.host()))return Collections.singletonList(address);return Dns.SYSTEM.lookup(host);})
            .connectionPool(new ConnectionPool(0,1,TimeUnit.SECONDS))
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(TCP_TIMEOUT_MS,TimeUnit.MILLISECONDS).readTimeout(6,TimeUnit.SECONDS)
            .callTimeout(9,TimeUnit.SECONDS).build();
        Request request=new Request.Builder().url(url).header("User-Agent","QiduReader/0.4 network-diagnostic").build();
        Call call=client.newCall(request);Source.CallGroup group=Source.currentGroup();if(group!=null)group.add(call);
        try(Response response=call.execute()){
            out.append(family.label).append(" HTTPS HTTP ").append(response.code()).append('\n');
            if(!response.isSuccessful()||response.body()==null)return;
            try{
                String json=Source.read(response.body().byteStream(),RuleStream.MAX_BYTES);
                out.append(family.label).append(" JSON 下载和解析成功：").append(parseJson(json)).append('\n');
            }catch(Exception e){out.append(family.label).append(" JSON 下载已完成，解析失败：")
                .append(e instanceof Source.Invalid?e.getMessage():"JSON 格式错误").append('\n');}
        }catch(IOException|RuntimeException e){
            out.append(family.label).append(" HTTPS 失败：").append(Repository.explain(e)).append('\n');
        }finally{if(group!=null)group.remove(call);client.connectionPool().evictAll();}
    }
}
