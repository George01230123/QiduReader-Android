// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.util.*;
import javax.net.ssl.*;
import okhttp3.*;

/** Shared TLS baseline. Diagnostic version selection never changes production policy. */
final class TlsPolicy {
 static final ConnectionSpec MODERN=new ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
     .tlsVersions(TlsVersion.TLS_1_3,TlsVersion.TLS_1_2).cipherSuites(modernCiphers()).build();
 private static CipherSuite[] modernCiphers(){
  List<CipherSuite> safe=new ArrayList<>();
  for(CipherSuite suite:ConnectionSpec.MODERN_TLS.cipherSuites()){
   String name=suite.javaName();if(!name.contains("3DES")&&!name.contains("RC4")&&!name.contains("_NULL_")&&!name.contains("_anon_"))safe.add(suite);
  }
  return safe.toArray(new CipherSuite[0]);
 }
 private TlsPolicy(){}
 static void configure(SSLSocket socket,String host,String version)throws SSLHandshakeException{
  if(version!=null&&!version.equals("TLSv1.2")&&!version.equals("TLSv1.3"))throw new SSLHandshakeException("Unsupported protocol diagnostic selection");
  List<String> protocols=new ArrayList<>(),ciphers=new ArrayList<>();
  for(String enabled:socket.getEnabledProtocols())if((enabled.equals("TLSv1.2")||enabled.equals("TLSv1.3"))&&(version==null||version.equals(enabled)))protocols.add(enabled);
  if(protocols.isEmpty())throw new SSLHandshakeException("No appropriate protocol: device has not enabled the requested TLS version");
  for(String enabled:socket.getEnabledCipherSuites())if(MODERN.cipherSuites().contains(CipherSuite.forJavaName(enabled)))ciphers.add(enabled);
  if(ciphers.isEmpty())throw new SSLHandshakeException("No available cipher suite under modern TLS policy");
  socket.setEnabledProtocols(protocols.toArray(new String[0]));socket.setEnabledCipherSuites(ciphers.toArray(new String[0]));
  SSLParameters parameters=socket.getSSLParameters();parameters.setEndpointIdentificationAlgorithm("HTTPS");
  parameters.setServerNames(Collections.singletonList(new SNIHostName(host)));socket.setSSLParameters(parameters);
 }
 static String describe(OkHttpClient client,String host){
  return "TLS 策略 "+client.connectionSpecs()+"\nSNI 目标域名 "+host+"；使用域名 URL，连接 IP 单独固定\n"
    +"TLS 实现 "+client.sslSocketFactory().getClass().getName()+"\nHTTP 协议 "+client.protocols()+"；证书链和域名验证开启；不进行弱协议回退\n"
    +"设备时间（UTC） "+java.time.Instant.now()+"\n";
 }
}
