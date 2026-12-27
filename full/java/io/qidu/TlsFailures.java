// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.io.*;
import java.net.SocketTimeoutException;
import java.security.cert.*;
import java.util.*;
import javax.net.ssl.*;

/** Recognizes evidence in TLS exceptions; never infers who reset a connection. */
final class TlsFailures {
 private TlsFailures(){}
 static List<Throwable> chain(Throwable error){
  List<Throwable> out=new ArrayList<>();Set<Throwable> seen=Collections.newSetFromMap(new IdentityHashMap<>());
  while(error!=null&&out.size()<32&&seen.add(error)){out.add(error);error=error.getCause();}return out;
 }
 static String certificate(Throwable error){
  List<Throwable> causes=chain(error);
  for(Throwable cause:causes){
   if(cause instanceof CertificateExpiredException||cause instanceof CertPathValidatorException&&((CertPathValidatorException)cause).getReason()==CertPathValidatorException.BasicReason.EXPIRED)
    return "HTTPS 证书验证失败：证书已过期。请核对设备日期与时区；时间正确时需站点更新证书。";
   if(cause instanceof CertificateNotYetValidException||cause instanceof CertPathValidatorException&&((CertPathValidatorException)cause).getReason()==CertPathValidatorException.BasicReason.NOT_YET_VALID)
    return "HTTPS 证书验证失败：证书尚未生效。请核对设备日期与时区，或由站点检查证书有效期。";
  }
  for(Throwable cause:causes){
   if(cause instanceof SSLPeerUnverifiedException){
    String message=String.valueOf(cause.getMessage()).toLowerCase(Locale.ROOT);
    return message.contains("hostname")?"HTTPS 证书验证失败：证书域名不匹配。请检查访问域名和站点证书，不会关闭域名校验。":"HTTPS 证书验证失败：无法验证服务器身份，请核对域名和证书链。";
   }
   if(cause instanceof CertPathValidatorException||cause instanceof CertPathBuilderException||cause instanceof CertificateException)
    return "HTTPS 证书验证失败：证书链不受信任、不完整或不符合系统安全策略。请检查设备时间和系统更新，由站点检查完整证书链；不会信任所有证书。";
  }
  return null;
 }
 static String negotiation(Throwable error){
  boolean tls=false;for(Throwable cause:chain(error))if(cause instanceof SSLException)tls=true;
  if(!tls)return null;
  for(Throwable cause:chain(error)){
   String m=String.valueOf(cause.getMessage()).toLowerCase(Locale.ROOT);
   if(m.contains("protocol_version")||m.contains("no appropriate protocol")||m.contains("unsupported protocol"))
    return "TLS 版本协商失败：设备与服务器没有可用的共同版本，或服务器拒绝所用版本。请对比 TLS 1.2 / 1.3 分项测试；不会启用 TLS 1.0 / 1.1。";
   if(m.contains("no cipher suites in common")||m.contains("no available cipher suite")||m.contains("insufficient_security"))
    return "TLS 密码套件协商失败或服务器安全策略拒绝。请检查服务器的现代 TLS 配置，不会启用弱密码套件。";
   if(m.contains("unrecognized_name"))return "TLS 服务器拒绝了 SNI 域名。请检查站点域名与虚拟主机配置，不会删除 SNI 或改用 IP URL。";
   if(m.contains("no_application_protocol"))return "TLS ALPN 应用协议协商被服务器拒绝。当前业务使用 HTTP/1.1，请检查服务器支持情况。";
   if(m.contains("certificate_required"))return "TLS 服务器要求客户端证书（双向 TLS）。当前书源不支持此授权方式，不会伪造证书或绕过授权。";
  }
  return null;
 }
 static String handshake(Throwable error){
  String reason=certificate(error);if(reason!=null)return reason;
  reason=negotiation(error);if(reason!=null)return reason;
  for(Throwable cause:chain(error))if(String.valueOf(cause.getMessage()).toLowerCase(Locale.ROOT).contains("connection reset"))
   return "TLS 握手阶段连接被重置（Connection reset），尚未收到 HTTP 响应。可能是服务器或网络路径终止连接，当前证据无法确定责任方；证书验证仍保持开启。";
  for(Throwable cause:chain(error))if(cause instanceof SocketTimeoutException)
   return "TLS 握手超时：TCP 已建立，但握手未在时限内完成。请对比 IPv4/IPv6、TLS 1.2/1.3，再检查站点及网络路径、路由器 MTU；不能据此认定证书有问题。";
  for(Throwable cause:chain(error))if(cause instanceof EOFException)
   return "TLS 握手期间对端提前关闭连接，未收到 HTTP 响应。请检查站点 TLS 服务与当前网络路径；当前证据无法确定责任方。";
  return "TLS 握手失败。可能涉及服务器协商策略、客户端证书要求或网络路径；未取得明确原因，证书和域名验证保持开启。";
 }
}
