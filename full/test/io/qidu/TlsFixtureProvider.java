package io.qidu;
import java.security.*;import org.junit.*;

/** Robolectric installs a global Conscrypt provider. Isolate JDK socket fixtures and restore its order. */
public abstract class TlsFixtureProvider {
 static javax.net.ssl.SSLSocketFactory sockets(okhttp3.tls.HandshakeCertificates certificates)throws Exception{
  javax.net.ssl.SSLContext context=javax.net.ssl.SSLContext.getInstance("TLS","SunJSSE");
  context.init(new javax.net.ssl.KeyManager[]{certificates.keyManager()},new javax.net.ssl.TrustManager[]{certificates.trustManager()},null);
  return context.getSocketFactory();
 }
 private static Provider removed;private static int position;
 @BeforeClass public static void isolateJdkProvider(){
  Provider[] providers=Security.getProviders();removed=null;
  for(int i=0;i<providers.length;i++)if(providers[i].getName().equals("Conscrypt")){removed=providers[i];position=i+1;Security.removeProvider(removed.getName());break;}
 }
 @AfterClass public static void restoreTestProvider(){if(removed!=null)Security.insertProviderAt(removed,position);removed=null;}
}
