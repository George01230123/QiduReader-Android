package io.qidu;
import java.util.*;import javax.net.ssl.*;import okhttp3.*;import org.junit.Test;import static org.junit.Assert.*;
public class TlsPolicyTest extends TlsFixtureProvider {
 @Test public void policyNeverOffersObsoleteCipherFallback(){
  for(CipherSuite cipher:TlsPolicy.MODERN.cipherSuites())assertFalse(cipher.javaName(),cipher.javaName().contains("3DES")||cipher.javaName().contains("RC4")||cipher.javaName().contains("_NULL_")||cipher.javaName().contains("_anon_"));
 }
 @Test public void rawDiagnosticAndBusinessUseOnlyModernProtocolsAndCiphers()throws Exception{
  try(SSLSocket socket=(SSLSocket)sockets(new okhttp3.tls.HandshakeCertificates.Builder().build()).createSocket()){
   TlsPolicy.configure(socket,"example.org",null);
   assertEquals("HTTPS",socket.getSSLParameters().getEndpointIdentificationAlgorithm());
   assertEquals("example.org",((SNIHostName)socket.getSSLParameters().getServerNames().get(0)).getAsciiName());
   assertFalse(Arrays.asList(socket.getEnabledProtocols()).contains("TLSv1"));
   assertFalse(Arrays.asList(socket.getEnabledProtocols()).contains("TLSv1.1"));
   assertTrue(Arrays.asList(socket.getEnabledProtocols()).contains("TLSv1.2"));
   for(String cipher:socket.getEnabledCipherSuites())assertTrue(cipher,TlsPolicy.MODERN.cipherSuites().contains(CipherSuite.forJavaName(cipher)));
  }
 }
 @Test public void versionProbeCannotEnableOldProtocols()throws Exception{
  try(SSLSocket socket=(SSLSocket)sockets(new okhttp3.tls.HandshakeCertificates.Builder().build()).createSocket()){
   TlsPolicy.configure(socket,"example.org","TLSv1.2");assertArrayEquals(new String[]{"TLSv1.2"},socket.getEnabledProtocols());
   assertThrows(SSLHandshakeException.class,()->TlsPolicy.configure(socket,"example.org","TLSv1"));
  }
 }
}
