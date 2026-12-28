// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.net.*;
import android.os.Build;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.URI;
import java.util.List;

/** Read-only active-network snapshot; never changes DNS or proxy settings. */
final class WifiDiagnostics {
    private WifiDiagnostics(){}
    static String describe(ConnectivityManager manager){
        StringBuilder out=new StringBuilder("网络环境（只读快照）\n");
        if(manager==null)return out.append("网络信息不可用；未获得系统连接服务\n").toString();
        try{
            Network active=manager.getActiveNetwork();
            if(active==null){
                out.append("网络：无默认网络\nWi-Fi：默认网络未使用 Wi-Fi\nDNS 服务器：不可用\n");
            }else{
                NetworkCapabilities caps=manager.getNetworkCapabilities(active);
                if(caps==null)out.append("网络能力：不可用\n");
                else{
                    out.append(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)?"Wi-Fi 已连接（默认网络）\n":"Wi-Fi：默认网络未使用 Wi-Fi\n");
                    out.append("移动网络：").append(caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)?"是":"否").append('\n');
                    out.append("VPN 默认链路：").append(caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)?"是":"否").append('\n');
                    out.append("互联网能力：").append(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)?"系统声明支持":"系统未声明支持").append('\n');
                    out.append("系统联网验证：").append(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)?"通过":"未通过或尚未完成").append('\n');
                    if(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL))out.append("警告：网络可能需要网页认证\n");
                }
                LinkProperties link=manager.getLinkProperties(active);
                if(link==null)out.append("DNS 服务器：不可用；系统未提供链路属性\n");
                else{
                    appendLink(out,link);
                    List<InetAddress> servers=link.getDnsServers();
                    out.append("DNS 服务器：");
                    if(servers.isEmpty())out.append("未公布（不能据此认定 DNS 故障）");
                    for(int i=0;i<servers.size();i++){
                        if(i>0)out.append(", ");out.append(servers.get(i).getHostAddress());
                    }
                    out.append("\nDNS 服务器属于内网不等于目标地址不安全，目标 A/AAAA 仍逐项检查。\n");
                    if(Build.VERSION.SDK_INT>=28){
                        String name=link.getPrivateDnsServerName();
                        out.append("私人 DNS：").append(link.isPrivateDnsActive()?"已启用":"当前未启用");
                        if(name!=null&&!name.isEmpty())out.append("；严格模式 ").append(safe(name));
                        else if(link.isPrivateDnsActive())out.append("；自动模式");
                        out.append('\n');
                    }else out.append("Android 8 不提供私人 DNS 状态接口\n");
                    out.append("链路 HTTP 代理：").append(proxy(link.getHttpProxy())).append('\n');
                }
            }
            out.append("系统默认 HTTP 代理：").append(proxy(manager.getDefaultProxy())).append('\n');
        }catch(SecurityException e){out.append("网络信息不可用：系统拒绝读取网络状态\n");}
        catch(RuntimeException e){out.append("网络信息部分不可用：系统未提供完整状态\n");}
        appendJavaProxy(out);
        out.append("应用 DNS：按请求绑定当前默认网络的系统 DNS；应用不缓存解析结果。系统及路由器缓存可能仍存在。\n");
        out.append("应用连接代理：").append(Proxy.NO_PROXY.equals(Source.client.proxy())?"未配置 HTTP/SOCKS 代理；不表示绕过 VPN，仍遵循默认网络路由":"由应用网络策略管理").append('\n');
        out.append("若目标返回 198.18.0.0/15 或其他保留地址，将停止连接。请检查 VPN Fake-IP 模式、私人 DNS、Wi-Fi 路由器 DNS 和网络 DNS 映射；此快照不能确定由哪个设备改写解析。\n");
        return out.toString();
    }
    private static void appendLink(StringBuilder out,LinkProperties link){
        String name=link.getInterfaceName();
        out.append("接口：").append(name==null||name.isEmpty()?"未公布":safe(name)).append('\n');
        int mtu=Build.VERSION.SDK_INT>=29?link.getMtu():0;
        out.append("链路 MTU：").append(mtu>0?Integer.toString(mtu):"未公布").append('\n');
        out.append("链路地址：");
        List<LinkAddress> addresses=link.getLinkAddresses();
        if(addresses.isEmpty())out.append("未公布");
        for(int i=0;i<Math.min(16,addresses.size());i++){
            if(i>0)out.append(", ");LinkAddress address=addresses.get(i);
            out.append(address.getAddress().getHostAddress()).append('/').append(address.getPrefixLength());
        }
        if(addresses.size()>16)out.append("（其余省略）");
        out.append('\n');
        appendDefaultRoutes(out,link,4);appendDefaultRoutes(out,link,16);
        if(Build.VERSION.SDK_INT>=30){
            InetAddress dhcp=link.getDhcpServerAddress();
            out.append("DHCP 服务器：").append(dhcp==null?"未公布（不代表 DHCP 失败）":dhcp.getHostAddress()).append('\n');
        }else out.append("DHCP 服务器：此 Android 版本不提供链路查询接口\n");
        out.append("网关可达性：未主动探测；默认路由已配置不代表网关或互联网可达。\n");
        out.append("DNS 服务器可达性：未直接探测；以下域名解析耗时与结果是实际 DNS 调用证据。\n");
        out.append("PMTU/MSS、IPv6 路由器通告和防火墙：此快照无法判定。若 TCP 成功但 TLS 持续超时，请对照 IPv4/IPv6 测试，再检查路由器 IPv6 路由、防火墙及 MTU。\n");
    }
    private static void appendDefaultRoutes(StringBuilder out,LinkProperties link,int family){
        String label=family==4?"IPv4":"IPv6";int count=0;
        out.append(label).append(" 默认路由：");
        for(RouteInfo route:link.getRoutes()){
            if(!route.isDefaultRoute()||route.getDestination().getAddress().getAddress().length!=family)continue;
            if(count++==0)out.append("已配置 ");else out.append(", ");
            InetAddress gateway=route.getGateway();
            out.append(gateway!=null&&!gateway.isAnyLocalAddress()?gateway.getHostAddress():"直连");
            String name=route.getInterface();if(name!=null&&!name.isEmpty())out.append("（").append(safe(name)).append('）');
            if(count>=4){out.append("（最多显示 4 条）");break;}
        }
        if(count==0)out.append("未公布（不能据此确定系统不存在其他路由）");
        out.append('\n');
    }
    private static String proxy(ProxyInfo proxy){
        if(proxy==null)return "未配置";
        if(proxy.getPacFileUrl()!=null&&!Uri.EMPTY.equals(proxy.getPacFileUrl()))return "已配置 PAC（配置地址已隐藏）";
        return "HTTP "+safe(proxy.getHost())+":"+proxy.getPort();
    }
    private static String safe(String value){
        if(value==null)return "未知";
        String clean=value.replaceAll("[\\p{Cntrl}\\p{Cf}]","");
        return clean.substring(0,Math.min(160,clean.length()));
    }
    private static void appendJavaProxy(StringBuilder out){
        try{
            ProxySelector selector=ProxySelector.getDefault();
            out.append("系统 Java 代理选择（HTTPS）：");
            if(selector==null)out.append("未提供");
            else{
                List<Proxy> proxies=selector.select(URI.create("https://example.org/"));
                if(proxies==null||proxies.isEmpty())out.append("未提供");
                else for(int i=0;i<Math.min(4,proxies.size());i++){
                    if(i>0)out.append(", ");
                    Proxy proxy=proxies.get(i);out.append(proxy.type());
                    if(proxy.address() instanceof InetSocketAddress){
                        InetSocketAddress address=(InetSocketAddress)proxy.address();
                        out.append(' ').append(safe(address.getHostString())).append(':').append(address.getPort());
                    }
                }
            }
            out.append("（仅查询配置，不建立代理连接；实际选择可随目标变化）\n");
        }catch(RuntimeException e){out.append("系统 Java 代理选择：不可用\n");}
    }
}
