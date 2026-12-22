package io.qidu;

import java.net.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.*;
import org.junit.*;
import static org.junit.Assert.*;

public class DualStackTest {
    @Before public void reset(){AddressHealth.clear();}
    @Test public void tlsResetMovesToIpv4InsteadOfRepeatingFirstIpv6()throws Exception{
        List<String> attempted=new ArrayList<>();
        InetAddress v6=InetAddress.getByName("2606:4700::1111"),v4=InetAddress.getByName("8.8.8.8");
        OkHttpClient http=Source.client.newBuilder().dns(h->List.of(v6,v4)).addInterceptor(c->{
            List<InetAddress> addresses=((okhttp3.internal.connection.RealCall)c.call()).getClient().dns().lookup(c.request().url().host());
            InetAddress actual=addresses.get(0);attempted.add(actual.getHostAddress());
            if(actual.getAddress().length==16)throw new SocketException("Connection reset");
            return new Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(ResponseBody.create(MediaType.get("text/plain"),"fallback success")).build();
        }).build();
        assertEquals("fallback success",Source.download(http,HttpUrl.get("https://dual.example.org/"),100));
        assertEquals(List.of(v6.getHostAddress(),v4.getHostAddress()),attempted);
    }
    @Test public void tlsWrappedResetMayFallbackButCertificateFailureMustStop()throws Exception{
        javax.net.ssl.SSLHandshakeException reset=new javax.net.ssl.SSLHandshakeException("reset during TLS");reset.initCause(new SocketException("Connection reset"));
        assertTrue(NetworkTransport.retryable(reset));
        javax.net.ssl.SSLHandshakeException certificate=new javax.net.ssl.SSLHandshakeException("bad certificate");certificate.initCause(new java.security.cert.CertificateException());
        assertFalse(NetworkTransport.retryable(certificate));
        assertFalse(NetworkTransport.retryable(new javax.net.ssl.SSLPeerUnverifiedException("hostname mismatch")));
    }
    @Test public void serverBusyRetriesAreBoundedAndRateLimitIsNotHammered()throws Exception{
        AtomicInteger count=new AtomicInteger();
        OkHttpClient http=Source.client.newBuilder().dns(h->List.of(InetAddress.getByName("8.8.8.8")))
            .addInterceptor(c->new Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1)
                .code(count.incrementAndGet()<3?503:200).message("test").body(ResponseBody.create(MediaType.get("text/plain"),"ready")).build()).build();
        assertEquals("ready",Source.download(http,HttpUrl.get("https://busy.example.org/"),100));assertEquals(3,count.get());
        count.set(0);
        OkHttpClient limited=Source.client.newBuilder().dns(h->List.of(InetAddress.getByName("8.8.8.8")))
            .addInterceptor(c->{count.incrementAndGet();return new Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(429).message("limited")
                .header("Retry-After","60").body(ResponseBody.create(MediaType.get("text/plain"),"")).build();}).build();
        assertThrows(Source.Invalid.class,()->Source.download(limited,HttpUrl.get("https://busy.example.org/"),100));assertEquals(1,count.get());
    }
    @Test public void addressHealthNeverAddsAnAddressAbsentFromCurrentDns()throws Exception{
        InetAddress v6=InetAddress.getByName("2606:4700::1111"),v4=InetAddress.getByName("8.8.8.8"),other=InetAddress.getByName("1.1.1.1");
        assertEquals(List.of(v6,v4,other),AddressHealth.order("a",List.of(v6,v4,other)));
        AddressHealth.success("a",v4);assertEquals(v4,AddressHealth.order("a",List.of(v6,v4)).get(0));
        assertEquals(List.of(v6),AddressHealth.order("a",List.of(v6)));
        AddressHealth.clear();assertEquals(v6,AddressHealth.order("a",List.of(v6,v4)).get(0));
    }
    @Test public void ipv4FailureCanFallbackToIpv6()throws Exception{
        AtomicInteger count=new AtomicInteger();
        OkHttpClient http=Source.client.newBuilder().dns(h->List.of(InetAddress.getByName("8.8.8.8"),InetAddress.getByName("2606:4700::1111")))
            .addInterceptor(c->{InetAddress ip=((okhttp3.internal.connection.RealCall)c.call()).getClient().dns().lookup(c.request().url().host()).get(0);count.incrementAndGet();
                if(ip.getAddress().length==4)throw new ConnectException("unreachable");
                return new Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(ResponseBody.create(MediaType.get("text/plain"),"ipv6 success")).build();}).build();
        assertEquals("ipv6 success",Source.download(http,HttpUrl.get("https://reverse.example.org/"),100));assertEquals(2,count.get());
    }
    @Test public void realTlsHandshakeResetFallsBackWithHostnameVerificationIntact()throws Exception{
        okhttp3.tls.HeldCertificate cert=new okhttp3.tls.HeldCertificate.Builder().addSubjectAlternativeName("tls-fallback.example.org").build();
        okhttp3.tls.HandshakeCertificates server=new okhttp3.tls.HandshakeCertificates.Builder().heldCertificate(cert).build();
        okhttp3.tls.HandshakeCertificates trust=new okhttp3.tls.HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate()).build();
        List<String> routes=Collections.synchronizedList(new ArrayList<>());
        try(java.net.ServerSocket reset=new java.net.ServerSocket(0,1,InetAddress.getLoopbackAddress());
            okhttp3.mockwebserver.MockWebServer site=new okhttp3.mockwebserver.MockWebServer()){
            Thread peer=new Thread(()->{try(Socket socket=reset.accept()){socket.getInputStream().read();socket.setSoLinger(true,0);}catch(Exception ignored){}});peer.setDaemon(true);peer.start();
            site.useHttps(server.sslSocketFactory(),false);site.start();site.enqueue(new okhttp3.mockwebserver.MockResponse().setBody("verified fallback"));
            javax.net.SocketFactory sockets=new javax.net.SocketFactory(){
                public Socket createSocket(){return new Socket(){public void connect(SocketAddress target,int timeout)throws java.io.IOException{
                    InetAddress address=((InetSocketAddress)target).getAddress();routes.add(address.getHostAddress());
                    super.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(),address.getAddress().length==16?reset.getLocalPort():site.getPort()),timeout);
                }};}
                public Socket createSocket(String a,int b)throws java.io.IOException{throw new java.io.IOException();}
                public Socket createSocket(String a,int b,InetAddress c,int d)throws java.io.IOException{throw new java.io.IOException();}
                public Socket createSocket(InetAddress a,int b)throws java.io.IOException{throw new java.io.IOException();}
                public Socket createSocket(InetAddress a,int b,InetAddress c,int d)throws java.io.IOException{throw new java.io.IOException();}
            };
            InetAddress six=InetAddress.getByName("2606:4700::1111"),four=InetAddress.getByName("8.8.8.8");
            OkHttpClient http=Source.client.newBuilder().socketFactory(sockets).dns(h->List.of(six,four))
                .sslSocketFactory(trust.sslSocketFactory(),trust.trustManager()).build();
            assertEquals("verified fallback",Source.download(http,HttpUrl.get("https://tls-fallback.example.org/chapter"),100));
            assertEquals(List.of(six.getHostAddress(),four.getHostAddress()),routes);
            assertEquals("tls-fallback.example.org",site.takeRequest().getHeader("Host"));
        }
    }
}
