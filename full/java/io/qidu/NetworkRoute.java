// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.net.*;
import java.net.*;
import java.util.*;
import javax.net.SocketFactory;
import okhttp3.*;

/** One request's default Android network. Never selects an underlying network to bypass a VPN. */
final class NetworkRoute {
    static volatile ConnectivityManager applicationConnectivity;
    private static final java.util.concurrent.atomic.AtomicLong generation=new java.util.concurrent.atomic.AtomicLong();
    private static final Set<Call> activeCalls=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final Set<Socket> activeSockets=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final long revision=generation.get();
    static void invalidate(){generation.incrementAndGet();for(Call call:activeCalls)call.cancel();for(Socket socket:activeSockets)try{socket.close();}catch(java.io.IOException ignored){}}
    static final class Changed extends UnknownHostException {
        Changed(){super("网络已切换，请重新检测或重试；不会沿用上一网络的 DNS 地址");}
    }
    private final ConnectivityManager manager;
    private final Network network;
    private final SocketFactory sockets;
    private final String description;
    private NetworkRoute(ConnectivityManager manager,Network network,SocketFactory sockets,String description){
        this.manager=manager;this.network=network;this.sockets=sockets;this.description=description;
    }
    static NetworkRoute capture(ConnectivityManager manager)throws Source.Invalid {
        if(manager==null)return new NetworkRoute(null,null,null,"请求网络：系统默认路由（网络状态不可用）\n");
        try{
            Network network=manager.getActiveNetwork();
            if(network==null)throw new Source.Invalid("网络已断开，请连接 Wi-Fi 或移动网络后重试。");
            NetworkCapabilities caps=manager.getNetworkCapabilities(network);
            String label=caps!=null&&caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)?"VPN":
                caps!=null&&caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)?"Wi-Fi":
                caps!=null&&caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)?"移动网络":"系统默认网络";
            return new NetworkRoute(manager,network,network.getSocketFactory(),"请求网络："+label+" #"+network.getNetworkHandle()
                +"\nDNS 与连接绑定同一默认网络；不会绕过 VPN 或切换到底层 Wi-Fi。\n");
        }catch(SecurityException e){throw new Source.Invalid("无法读取默认网络，请检查应用的网络状态权限。");}
    }
    boolean bound(){return network!=null;}
    String describe(){return description;}
    void check()throws Changed {
        if(manager!=null&&(revision!=generation.get()||!network.equals(manager.getActiveNetwork())))throw new Changed();
    }
    void track(Call call)throws Changed {
        if(!bound())return;
        check();activeCalls.add(call);
        try{check();}catch(Changed changed){activeCalls.remove(call);call.cancel();throw changed;}
    }
    void untrack(Call call){activeCalls.remove(call);}
    void track(Socket socket)throws Changed {
        if(!bound())return;
        check();activeSockets.add(socket);
        try{check();}catch(Changed changed){activeSockets.remove(socket);try{socket.close();}catch(java.io.IOException ignored){}throw changed;}
    }
    void untrack(Socket socket){activeSockets.remove(socket);}
    Response execute(Call call)throws java.io.IOException {track(call);return call.execute();}
    Dns dns(){return host->{
        check();List<InetAddress> addresses=network==null?Dns.SYSTEM.lookup(host):Arrays.asList(network.getAllByName(host));
        check();return addresses;
    };}
    SocketFactory sockets(){return sockets==null?SocketFactory.getDefault():sockets;}
    OkHttpClient apply(OkHttpClient base){return network==null?base:base.newBuilder().socketFactory(sockets).build();}
}
