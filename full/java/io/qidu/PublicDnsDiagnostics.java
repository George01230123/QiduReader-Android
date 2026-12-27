// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Collections;
import java.util.concurrent.TimeUnit;
import okhttp3.*;
import org.json.*;

/** Explicit diagnostic only: these answers never enter the application resolver or route list. */
final class PublicDnsDiagnostics {
    private PublicDnsDiagnostics(){}
    static String run(String hostname){
        StringBuilder out=new StringBuilder("公共 DNS 对照（Google HTTPS DNS，仅诊断）\n");
        out.append("仅向 dns.google 查询此域名，不发送原始 URL、查询参数或正文。结果不用于业务连接，不会替换系统 DNS。\n");
        try{
            if(hostname==null||!hostname.matches("[a-zA-Z0-9.-]+"))throw new Source.Invalid("诊断域名无效");
            String host=Source.url("https://"+hostname+"/",null).host();
            NetworkRoute route=NetworkRoute.capture(NetworkRoute.applicationConnectivity);out.append(route.describe());
            Repository resolver=new Repository(route.dns());
            OkHttpClient client=Source.client.newBuilder().dns(h->{
                if(!h.equals("dns.google"))throw new UnknownHostException("公共 DNS 目标改变");
                return resolver.lookup(h);
            }).connectionPool(new ConnectionPool(0,1,TimeUnit.SECONDS))
                .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false)
                .connectTimeout(3,TimeUnit.SECONDS).readTimeout(3,TimeUnit.SECONDS).callTimeout(5,TimeUnit.SECONDS).build();
            client=route.apply(client);
            try{
                for(int type:new int[]{1,28}){
                    NetworkTransport.checkCancelled();
                    String label=type==1?"A":"AAAA";
                    long start=System.nanoTime();
                    HttpUrl url=new HttpUrl.Builder().scheme("https").host("dns.google").addPathSegment("resolve")
                        .addQueryParameter("name",host).addQueryParameter("type",label).build();
                    Call call=client.newCall(new Request.Builder().url(url).header("Accept","application/dns-json")
                        .header("User-Agent","QiduReader/0.4 network-diagnostic").build());
                    Source.CallGroup group=Source.currentGroup();if(group!=null)group.add(call);
                    try(Response response=route.execute(call)){
                        route.check();
                        if(!response.isSuccessful()||response.body()==null)out.append(label).append(" 查询失败：").append(Source.httpError(response.code())).append('\n');
                        else {String result=parse(NetworkTransport.text(response,65536),type);route.check();out.append(result);}
                    }catch(IOException e){
                        NetworkTransport.checkCancelled();
                        out.append(label).append(" 查询失败：").append(Repository.explain(e)).append('\n');
                    }finally{
                        route.untrack(call);
                        if(group!=null)group.remove(call);
                        out.append(label).append(" 对照查询耗时 ").append(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start)).append(" ms\n");
                    }
                }
            }finally{client.connectionPool().evictAll();}
        }catch(Exception e){out.append("公共 DNS 对照未完成：").append(Repository.explain(e)).append('\n');}
        out.append("对照结果不同只能说明解析路径存在差异，不能单独确定私人 DNS、路由器或网络中间设备的责任。\n");
        return out.toString();
    }
    static String parse(String body,int type)throws Source.Invalid{
        String label=type==1?"A":"AAAA";
        if(type!=1&&type!=28)throw invalid();
        try{
            JSONObject json=new JSONObject(body);
            Object status=json.get("Status");
            if(!(status instanceof Number))throw invalid();
            int code=json.getInt("Status");
            if(code!=0)return label+" 公共 DNS 查询失败："+(code==3?"NXDOMAIN（域名不存在）":"状态码 "+code)+"\n";
            JSONArray answers=json.optJSONArray("Answer");
            if(answers==null)return "公共 DNS 未返回 "+label+" 记录\n";
            if(answers.length()>512)throw invalid();
            StringBuilder out=new StringBuilder();int count=0;
            for(int i=0;i<answers.length();i++){
                JSONObject answer=answers.getJSONObject(i);
                if(answer.getInt("type")!=type)continue;
                if(++count>64)throw invalid();
                String raw=answer.getString("data");
                InetAddress address=literal(raw,type);
                out.append("公共 DNS ").append(label).append(' ').append(address.getHostAddress())
                    .append(Source.allowed(address)?" 公网允许\n":" 安全拦截（非公网目标，不会连接）\n");
            }
            return count==0?"公共 DNS 未返回 "+label+" 记录\n":out.toString();
        }catch(JSONException|UnknownHostException e){throw invalid();}
    }
    private static InetAddress literal(String raw,int type)throws UnknownHostException,Source.Invalid{
        if(type==1){
            if(!raw.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))throw invalid();
            String[] pieces=raw.split("\\.");byte[] bytes=new byte[4];
            for(int i=0;i<4;i++){int part=Integer.parseInt(pieces[i]);if(part>255)throw invalid();bytes[i]=(byte)part;}
            return InetAddress.getByAddress(bytes);
        }
        // A colon and numeric alphabet ensure getByName cannot perform a hostname lookup.
        if(raw.length()>45||!raw.contains(":")||!raw.matches("[0-9a-fA-F:.]+"))throw invalid();
        return InetAddress.getByName(raw);
    }
    private static Source.Invalid invalid(){return new Source.Invalid("公共 DNS JSON 或地址格式错误");}
}
