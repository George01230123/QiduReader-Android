package io.qidu;

import java.net.*;
import java.nio.charset.Charset;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import okhttp3.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class NetworkRepairTest {
    @Test public void repositoryReadTimeoutIsPreservedRatherThanReducedToSixSeconds()throws Exception{
        OkHttpClient http=responseClient(c->{
            assertEquals(25000,c.readTimeoutMillis());
            return response(c,200,"text/plain",new byte[]{65});
        }).newBuilder().readTimeout(25,java.util.concurrent.TimeUnit.SECONDS).build();
        assertEquals("A",Source.download(http,HttpUrl.get("https://timeouts.example.org/"),100));
    }
    private OkHttpClient responseClient(Interceptor interceptor){
        return Source.client.newBuilder().dns(h->List.of(InetAddress.getByName("8.8.8.8")))
            .addInterceptor(interceptor).build();
    }
    private Response response(Interceptor.Chain chain,int code,String type,byte[] bytes){
        return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code)
            .message("test").body(ResponseBody.create(MediaType.get(type),bytes)).build();
    }
    @Test public void honorsGbkResponseCharset()throws Exception{
        OkHttpClient client=responseClient(c->response(c,200,"text/html; charset=GBK","章节正文".getBytes(Charset.forName("GBK"))));
        assertEquals("章节正文",Source.download(client,HttpUrl.get("https://example.org/chapter"),100));
    }
    @Test public void honorsHtmlMetaCharset()throws Exception{
        String html="<meta charset=gb2312><p>目录章节</p>";
        OkHttpClient client=responseClient(c->response(c,200,"text/html",html.getBytes(Charset.forName("GBK"))));
        assertEquals(html,Source.download(client,HttpUrl.get("https://example.org/toc"),200));
    }
    @Test public void followsSafeRedirectAndPreservesReferer()throws Exception{
        AtomicInteger count=new AtomicInteger();
        OkHttpClient client=responseClient(c->{
            if(count.getAndIncrement()==0)return response(c,302,"text/html",new byte[0]).newBuilder().header("Location","/final").build();
            assertEquals("/final",c.request().url().encodedPath());
            assertEquals("https://example.org/",c.request().header("Referer"));
            return response(c,200,"text/plain","正文".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        });
        assertEquals("正文",Source.download(client,HttpUrl.get("https://example.org/start"),100));
        assertEquals(2,count.get());
    }
    @Test public void retriesResetButNever403()throws Exception{
        AtomicInteger count=new AtomicInteger();
        OkHttpClient client=responseClient(c->{if(count.incrementAndGet()<3)throw new SocketException("Connection reset");
            return response(c,200,"text/plain",new byte[]{65});});
        assertEquals("A",Source.download(client,HttpUrl.get("https://example.org/"),100));
        assertEquals(3,count.get());
        count.set(0);
        OkHttpClient forbidden=responseClient(c->{count.incrementAndGet();return response(c,403,"text/plain",new byte[0]);});
        assertThrows(Source.Invalid.class,()->Source.download(forbidden,HttpUrl.get("https://example.org/"),100));
        assertEquals(1,count.get());
    }
    @Test public void reservedDnsReportExplainsWifiWithoutLeakingUrlSecrets()throws Exception{
        String report=NetworkDiagnostics.run("https://example.org/rules?token=secret-value#private",h->List.of(InetAddress.getByName("198.18.0.10")));
        assertFalse(report,report.contains("secret-value"));assertFalse(report,report.contains("#private"));
        assertTrue(report,report.contains("私人 DNS"));assertTrue(report,report.contains("路由器"));
    }
    @Test public void resetMessageDoesNotInventFailureStage(){
        assertFalse(Repository.explain(new SocketException("Connection reset")).contains("HTTP/TLS 响应前"));
    }
    @Test public void redirectRechecksDnsAndBlocksRebindingBeforeSecondRequest()throws Exception{
        AtomicInteger dns=new AtomicInteger(),requests=new AtomicInteger();
        OkHttpClient client=responseClient(c->{requests.incrementAndGet();return response(c,302,"text/html",new byte[0])
            .newBuilder().header("Location","/next").build();}).newBuilder().dns(h->List.of(InetAddress.getByName(dns.incrementAndGet()==1?"8.8.8.8":"198.18.0.10"))).build();
        assertThrows(Repository.Blocked.class,()->Source.download(client,HttpUrl.get("https://example.org/start"),100));
        assertEquals(2,dns.get());assertEquals(1,requests.get());
    }
    @Test public void permanentTlsErrorsNeverRetryAndTimeoutsAreBounded()throws Exception{
        AtomicInteger count=new AtomicInteger();
        OkHttpClient tls=responseClient(c->{count.incrementAndGet();throw new javax.net.ssl.SSLHandshakeException("test handshake");});
        assertThrows(javax.net.ssl.SSLHandshakeException.class,()->Source.download(tls,HttpUrl.get("https://example.org/"),100));
        assertEquals(1,count.get());count.set(0);
        OkHttpClient timeout=responseClient(c->{count.incrementAndGet();throw new SocketTimeoutException("read timeout");});
        assertThrows(SocketTimeoutException.class,()->Source.download(timeout,HttpUrl.get("https://example.org/"),100));
        assertEquals(3,count.get());
    }
    @Test public void downloadQueueOwnsRetryBudget()throws Exception{
        AtomicInteger count=new AtomicInteger();Source.CallGroup group=new Source.CallGroup(true);Source.enterCallGroup(group);
        try{
            OkHttpClient client=responseClient(c->{count.incrementAndGet();throw new SocketException("Connection reset");});
            assertThrows(SocketException.class,()->Source.download(client,HttpUrl.get("https://example.org/"),100));
            assertEquals(1,count.get());
        }finally{Source.leaveCallGroup(group);}
    }
    @Test public void cancelledGroupNeverResolvesOrSendsRequest()throws Exception{
        Source.CallGroup group=new Source.CallGroup();group.cancel();Source.enterCallGroup(group);
        try{
            OkHttpClient client=Source.client.newBuilder().dns(h->{fail("cancelled DNS");return List.of();}).build();
            assertThrows(java.io.InterruptedIOException.class,()->Source.download(client,HttpUrl.get("https://example.org/"),100));
        }finally{Source.leaveCallGroup(group);}
    }
    @Test public void cookiesFromRedirectAreSentOnlyToMatchingOrigin()throws Exception{
        AtomicInteger count=new AtomicInteger();
        try(okhttp3.mockwebserver.MockWebServer site=new okhttp3.mockwebserver.MockWebServer()){
            okhttp3.tls.HeldCertificate cert=new okhttp3.tls.HeldCertificate.Builder().addSubjectAlternativeName("example.org").build();
            okhttp3.tls.HandshakeCertificates server=new okhttp3.tls.HandshakeCertificates.Builder().heldCertificate(cert).build();
            okhttp3.tls.HandshakeCertificates trust=new okhttp3.tls.HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate()).build();
            site.useHttps(server.sslSocketFactory(),false);site.start();
            OkHttpClient http=Source.client.newBuilder().socketFactory(TransportTest.localSockets(site.getPort()))
                .sslSocketFactory(trust.sslSocketFactory(),trust.trustManager()).dns(h->List.of(InetAddress.getByName("8.8.8.8"))).build();
            site.enqueue(new okhttp3.mockwebserver.MockResponse().setResponseCode(302).setHeader("Location","/chapter")
                .setHeader("Set-Cookie","session=temporary; Secure; HttpOnly; Path=/"));
            site.enqueue(new okhttp3.mockwebserver.MockResponse().setBody("正文"));
            assertEquals("正文",Source.download(http,HttpUrl.get("https://example.org/start"),100));
            site.takeRequest();assertTrue(site.takeRequest().getHeader("Cookie").contains("session=temporary"));
        }
    }
}
