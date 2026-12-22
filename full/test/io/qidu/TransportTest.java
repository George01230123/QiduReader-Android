// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import org.junit.Test;
import static org.junit.Assert.*;
import okhttp3.*;
import okhttp3.mockwebserver.*;
import okhttp3.tls.*;

public class TransportTest {
    // Test-only routing: keep production's public DNS validation intact while dialing the fixture.
    static javax.net.SocketFactory localSockets(int port){return new javax.net.SocketFactory(){
        public java.net.Socket createSocket(){return new java.net.Socket(){
            @Override public void connect(java.net.SocketAddress endpoint,int timeout)throws java.io.IOException{
                super.connect(new java.net.InetSocketAddress("127.0.0.1",port),timeout);
            }
        };}
        public java.net.Socket createSocket(String h,int p)throws java.io.IOException{throw new java.io.IOException("unused");}
        public java.net.Socket createSocket(String h,int p,java.net.InetAddress a,int l)throws java.io.IOException{throw new java.io.IOException("unused");}
        public java.net.Socket createSocket(java.net.InetAddress h,int p)throws java.io.IOException{throw new java.io.IOException("unused");}
        public java.net.Socket createSocket(java.net.InetAddress h,int p,java.net.InetAddress a,int l)throws java.io.IOException{throw new java.io.IOException("unused");}
    };}
    @Test public void httpsOnlyTransportChecksStatusAndSize()throws Exception{
        HeldCertificate cert=new HeldCertificate.Builder().addSubjectAlternativeName("localhost").build();
        HandshakeCertificates server=new HandshakeCertificates.Builder().heldCertificate(cert).build();
        HandshakeCertificates trust=new HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate()).build();
        try(MockWebServer site=new MockWebServer()){
            site.useHttps(server.sslSocketFactory(),false);
            site.start(java.net.InetAddress.getByName("127.0.0.1"),0);
            OkHttpClient http=Source.client.newBuilder().sslSocketFactory(trust.sslSocketFactory(),trust.trustManager())
                .socketFactory(localSockets(site.getPort()))
                .dns(host->java.util.Collections.singletonList(java.net.InetAddress.getByName("8.8.8.8"))).build();
            HttpUrl u=site.url("/chapter").newBuilder().host("localhost").build();
            site.enqueue(new MockResponse().setBody("灯塔"));
            assertEquals("灯塔",Source.download(http,u,30));
            site.enqueue(new MockResponse().setResponseCode(302).setHeader("Location","/elsewhere"));
            assertThrows(Source.Invalid.class,()->Source.download(http,u,30));
            site.enqueue(new MockResponse().setChunkedBody("too long",2));
            assertThrows(Source.Invalid.class,()->Source.download(http,u,3));
            assertEquals(3,site.getRequestCount());
        }
    }
}
