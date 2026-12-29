package io.qidu;
import java.net.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import okhttp3.*;
import okhttp3.mockwebserver.*;
import okhttp3.tls.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class RepositoryBudgetTest {
 @Test public void streamedBodyCanFinishWithinChosenBudgetAndIsStoppedAtItsDeadline()throws Exception{
  HeldCertificate cert=new HeldCertificate.Builder().addSubjectAlternativeName("budget.example.org").build();
  HandshakeCertificates server=new HandshakeCertificates.Builder().heldCertificate(cert).build();
  HandshakeCertificates trust=new HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate()).build();
  try(MockWebServer site=new MockWebServer()){
   site.useHttps(server.sslSocketFactory(),false);site.start(InetAddress.getByName("127.0.0.1"),0);
   OkHttpClient client=Source.client.newBuilder().sslSocketFactory(trust.sslSocketFactory(),trust.trustManager())
    .socketFactory(TransportTest.localSockets(site.getPort())).dns(h->Collections.singletonList(InetAddress.getByName("8.8.8.8")))
    .callTimeout(5,TimeUnit.SECONDS).build();
   HttpUrl url=HttpUrl.get("https://budget.example.org/rules");
   site.enqueue(new MockResponse().setBody("complete").setBodyDelay(300,TimeUnit.MILLISECONDS));
   assertEquals("complete",NetworkTransport.get(client,url,new Repository(client.dns()),r->NetworkTransport.text(r,100),null,2000));
   site.enqueue(new MockResponse().setBody("never complete before deadline").setBodyDelay(1000,TimeUnit.MILLISECONDS));
   long started=System.nanoTime();
   assertThrows(java.io.InterruptedIOException.class,()->NetworkTransport.get(client,url,new Repository(client.dns()),r->NetworkTransport.text(r,100),null,150));
   assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started)<1500);
   assertEquals(2,site.getRequestCount());
  }
 }
 @Test public void unsafeOrUnboundedBudgetsAreRejectedBeforeDns()throws Exception{
  OkHttpClient client=Source.client.newBuilder().dns(h->{fail("No DNS for invalid budget");return Collections.emptyList();}).build();
  for(long budget:new long[]{0,-1,600001,Long.MAX_VALUE})assertThrows(IllegalArgumentException.class,()->NetworkTransport.get(client,HttpUrl.get("https://example.org/"),new Repository(client.dns()),r->"",null,budget));
 }
}
