package io.qidu;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.*;
import javax.net.ssl.*;
import okhttp3.*;
import okhttp3.mockwebserver.*;
import okhttp3.tls.*;
import org.junit.Test;
import static org.junit.Assert.*;

/** Real loopback handshakes. Private routing and fixture CA trust exist only in this test. */
public class TlsHandshakeTest extends TlsFixtureProvider {
 static final String HOST="tls-fixture.example.org";
 static HeldCertificate root(){return new HeldCertificate.Builder().commonName("Fixture CA").certificateAuthority(1).build();}
 static HeldCertificate leaf(HeldCertificate issuer,String host,long begin,long end){
  return new HeldCertificate.Builder().addSubjectAlternativeName(host).signedBy(issuer).validityInterval(begin,end).build();
 }
 static final class Fixture implements AutoCloseable {
  final MockWebServer site=new MockWebServer();final AtomicInteger resolutions=new AtomicInteger();
  final AtomicReference<String> sni=new AtomicReference<>();final OkHttpClient client;
  Fixture(HeldCertificate certificate,HeldCertificate trusted,String serverVersion,boolean clientAuth,java.security.cert.X509Certificate... chain)throws Exception{
   HandshakeCertificates server=new HandshakeCertificates.Builder().heldCertificate(certificate,chain).build();
   site.useHttps(serverSockets(sockets(server),serverVersion,sni),false);if(clientAuth)site.requireClientAuth();
   site.setProtocols(Collections.singletonList(Protocol.HTTP_1_1));site.start(InetAddress.getByName("127.0.0.1"),0);
   HandshakeCertificates trust=new HandshakeCertificates.Builder().addTrustedCertificate(trusted.certificate()).build();
   client=Source.client.newBuilder().sslSocketFactory(sockets(trust),trust.trustManager())
    .socketFactory(TransportTest.localSockets(site.getPort())).dns(host->{resolutions.incrementAndGet();return Collections.singletonList(InetAddress.getByName("8.8.8.8"));})
    .readTimeout(400,TimeUnit.MILLISECONDS).callTimeout(2,TimeUnit.SECONDS).build();
  }
  String get(OkHttpClient http)throws IOException{return Source.download(http,HttpUrl.get("https://"+HOST+"/"),100);}
  public void close()throws IOException{site.close();}
 }
 static SSLSocketFactory serverSockets(SSLSocketFactory factory,String protocol,AtomicReference<String> sni){
  return new SSLSocketFactory(){
   java.net.Socket configure(java.net.Socket raw){
    SSLSocket socket=(SSLSocket)raw;if(protocol!=null)socket.setEnabledProtocols(new String[]{protocol});
    SSLParameters parameters=socket.getSSLParameters();parameters.setSNIMatchers(Collections.singletonList(new SNIMatcher(0){
     public boolean matches(SNIServerName name){sni.set(((SNIHostName)name).getAsciiName());return true;}
    }));socket.setSSLParameters(parameters);return socket;
   }
   public String[] getDefaultCipherSuites(){return factory.getDefaultCipherSuites();}
   public String[] getSupportedCipherSuites(){return factory.getSupportedCipherSuites();}
   public java.net.Socket createSocket(java.net.Socket s,String h,int p,boolean close)throws IOException{return configure(factory.createSocket(s,h,p,close));}
   public java.net.Socket createSocket(String h,int p)throws IOException{return configure(factory.createSocket(h,p));}
   public java.net.Socket createSocket(String h,int p,InetAddress local,int lp)throws IOException{return configure(factory.createSocket(h,p,local,lp));}
   public java.net.Socket createSocket(InetAddress h,int p)throws IOException{return configure(factory.createSocket(h,p));}
   public java.net.Socket createSocket(InetAddress h,int p,InetAddress local,int lp)throws IOException{return configure(factory.createSocket(h,p,local,lp));}
  };
 }
 @Test public void actualTls12AndTls13KeepDomainSniAndHostWhileIpIsPinned()throws Exception{
  for(String version:new String[]{"TLSv1.2","TLSv1.3"}){
   HeldCertificate root=root(),leaf=leaf(root,HOST,System.currentTimeMillis()-60000,System.currentTimeMillis()+3600000);
   try(Fixture f=new Fixture(leaf,root,version,false)){
    f.site.enqueue(new MockResponse().setBody("ok"));assertEquals("ok",f.get(f.client));
    RecordedRequest request=f.site.takeRequest(2,TimeUnit.SECONDS);assertNotNull(request);
    assertEquals(HOST,f.sni.get());assertEquals(HOST,request.getHeader("Host"));
    assertEquals(version,request.getHandshake().tlsVersion().javaName());
   }
  }
 }
 @Test public void wrongHostAndUnknownCaAreRejectedWithoutRetry()throws Exception{
  HeldCertificate root=root();long now=System.currentTimeMillis();
  for(boolean wrongHost:new boolean[]{true,false}){
   HeldCertificate leaf=leaf(root,wrongHost?"another.example.org":HOST,now-60000,now+3600000);
   try(Fixture f=new Fixture(leaf,wrongHost?root:root(),null,false)){
    f.site.enqueue(new MockResponse().setBody("must not be returned"));IOException error=assertThrows(IOException.class,()->f.get(f.client));
    assertTrue(Repository.explain(error),Repository.explain(error).contains(wrongHost?"域名不匹配":"证书链"));
    assertEquals(1,f.resolutions.get());assertFalse(NetworkTransport.retryable(error));
   }
  }
 }
 @Test public void expiredAndNotYetValidLeafAreRejectedWithoutRetry()throws Exception{
  HeldCertificate root=root();long now=System.currentTimeMillis();
  for(boolean expired:new boolean[]{true,false}){
   HeldCertificate leaf=leaf(root,HOST,expired?now-7200000:now+3600000,expired?now-3600000:now+7200000);
   try(Fixture f=new Fixture(leaf,root,null,false)){
    f.site.enqueue(new MockResponse().setBody("must not be returned"));IOException error=assertThrows(IOException.class,()->f.get(f.client));
    assertTrue(Repository.explain(error),Repository.explain(error).contains(expired?"过期":"尚未生效"));
    assertEquals(1,f.resolutions.get());assertFalse(NetworkTransport.retryable(error));
   }
  }
 }
 @Test public void missingIntermediateFailsAndCompleteChainSucceeds()throws Exception{
  HeldCertificate root=root();HeldCertificate intermediate=new HeldCertificate.Builder().commonName("Intermediate").certificateAuthority(0).signedBy(root).build();
  HeldCertificate leaf=leaf(intermediate,HOST,System.currentTimeMillis()-60000,System.currentTimeMillis()+3600000);
  try(Fixture f=new Fixture(leaf,root,null,false)){
   f.site.enqueue(new MockResponse().setBody("must not be returned"));IOException error=assertThrows(IOException.class,()->f.get(f.client));
   assertTrue(Repository.explain(error),Repository.explain(error).contains("证书链"));assertEquals(1,f.resolutions.get());
  }
  try(Fixture f=new Fixture(leaf,root,null,false,intermediate.certificate())){
   f.site.enqueue(new MockResponse().setBody("ok"));assertEquals("ok",f.get(f.client));
  }
 }
 @Test public void incompatibleVersionsAreRejectedWithoutWeakFallback()throws Exception{
  HeldCertificate root=root(),leaf=leaf(root,HOST,System.currentTimeMillis()-60000,System.currentTimeMillis()+3600000);
  try(Fixture f=new Fixture(leaf,root,"TLSv1.2",false)){
   f.site.enqueue(new MockResponse().setBody("must not be returned"));
   OkHttpClient only13=f.client.newBuilder().connectionSpecs(Collections.singletonList(new ConnectionSpec.Builder(TlsPolicy.MODERN).tlsVersions(TlsVersion.TLS_1_3).build())).build();
   assertThrows(IOException.class,()->f.get(only13));assertEquals(1,f.resolutions.get());
  }
 }
 @Test public void serverRequiringClientCertificateCannotReturnProtectedContent()throws Exception{
  HeldCertificate root=root(),leaf=leaf(root,HOST,System.currentTimeMillis()-60000,System.currentTimeMillis()+3600000);
  try(Fixture f=new Fixture(leaf,root,"TLSv1.2",true)){
   f.site.enqueue(new MockResponse().setBody("must not be returned"));assertThrows(IOException.class,()->f.get(f.client));
  }
 }
 @Test public void stalledHandshakeIsBoundedAndReportsTlsStage()throws Exception{
  java.util.concurrent.ExecutorService acceptor=java.util.concurrent.Executors.newSingleThreadExecutor();
  List<java.net.Socket> opened=new java.util.concurrent.CopyOnWriteArrayList<>();AtomicInteger resolutions=new AtomicInteger();
  try(ServerSocket stall=new ServerSocket(0,20,InetAddress.getByName("127.0.0.1"))){
   java.util.concurrent.Future<?> accepted=acceptor.submit(()->{try{for(int i=0;i<3;i++)opened.add(stall.accept());}catch(IOException ignored){}});
   HandshakeCertificates trust=new HandshakeCertificates.Builder().build();
   OkHttpClient client=Source.client.newBuilder().sslSocketFactory(sockets(trust),trust.trustManager())
    .socketFactory(TransportTest.localSockets(stall.getLocalPort())).dns(host->{resolutions.incrementAndGet();return Collections.singletonList(InetAddress.getByName("8.8.8.8"));})
    .readTimeout(200,TimeUnit.MILLISECONDS).callTimeout(1,TimeUnit.SECONDS).build();
   IOException error=assertThrows(IOException.class,()->Source.download(client,HttpUrl.get("https://"+HOST+"/"),100));
   assertTrue(Repository.explain(error)+"\n"+Repository.details(error),Repository.explain(error).contains("TLS 握手超时"));assertEquals(3,resolutions.get());
   accepted.get(2,TimeUnit.SECONDS);
  }finally{for(java.net.Socket socket:opened)socket.close();acceptor.shutdownNow();}
 }
 @Test public void earlyTlsCloseRetainsStageAndHasFiniteRetries()throws Exception{
  HeldCertificate root=root(),leaf=leaf(root,HOST,System.currentTimeMillis()-60000,System.currentTimeMillis()+3600000);
  try(Fixture f=new Fixture(leaf,root,null,false)){
   for(int i=0;i<3;i++)f.site.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START));
   IOException error=assertThrows(IOException.class,()->f.get(f.client));assertTrue(Repository.explain(error),Repository.explain(error).contains("TLS 握手"));
   assertEquals(3,f.resolutions.get());
  }
 }
}
