// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.net.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class NetworkDiagnosticsTest {
    @Test public void versionModesOnlyProbeTheirRequestedModernVersion()throws Exception{
        List<String> versions=new ArrayList<>();
        NetworkDiagnostics.Probe probe=new NetworkDiagnostics.Probe(){
            public void tcp(StringBuilder o,InetAddress a,NetworkDiagnostics.Family f){fail("not a TCP-only test");}
            public void tls(StringBuilder o,String h,InetAddress a,NetworkDiagnostics.Family f){fail("must specify version");}
            public void https(StringBuilder o,okhttp3.HttpUrl u,InetAddress a,NetworkDiagnostics.Family f,boolean r){fail("must not send HTTP");}
            public void tlsVersion(StringBuilder o,String h,InetAddress a,NetworkDiagnostics.Family f,String version){versions.add(version);}
        };
        for(NetworkDiagnostics.Mode mode:new NetworkDiagnostics.Mode[]{NetworkDiagnostics.Mode.TLS12,NetworkDiagnostics.Mode.TLS13})
            NetworkDiagnostics.run("https://example.org/",h->Collections.singletonList(InetAddress.getByName("8.8.8.8")),mode,probe);
        assertEquals(Arrays.asList("TLSv1.2","TLSv1.3"),versions);
    }
    @Test public void statusDoesNotTreatSecurityPolicyAdviceAsActualFailure(){
        assertEquals(0,NetworkDiagnostics.status("HTTP 协议 [http/1.1]；证书链和域名验证开启\nIPv4 HTTPS HTTP 200\n"));
        assertEquals(2,NetworkDiagnostics.status("HTTP 403：服务器拒绝访问\n"));
        assertEquals(0,NetworkDiagnostics.status("独立诊断：自动重试 0 次\nHTTPS 正文接收成功\n若返回保留地址将安全拦截"));
        assertEquals(2,NetworkDiagnostics.status("IPv4 198.18.0.10 安全拦截\n"));
        assertEquals(2,NetworkDiagnostics.status("IPv6 TLS 2606:4700::1111 失败：TLS 握手失败\n"));
        assertEquals(1,NetworkDiagnostics.status("警告 剩余地址未测试\n"));
    }
    private static final class Probes implements NetworkDiagnostics.Probe {
        final List<String> attempts=new ArrayList<>();
        public void tcp(StringBuilder out,InetAddress ip,NetworkDiagnostics.Family family){attempts.add("TCP "+ip.getHostAddress());}
        public void tls(StringBuilder out,String host,InetAddress ip,NetworkDiagnostics.Family family){attempts.add("TLS "+ip.getHostAddress());}
        public void https(StringBuilder out,okhttp3.HttpUrl url,InetAddress ip,NetworkDiagnostics.Family family,boolean repository){attempts.add((repository?"仓库 ":"HTTPS ")+ip.getHostAddress());}
    }
    private List<InetAddress> dualStack()throws Exception{return Arrays.asList(InetAddress.getByName("2606:4700::1111"),InetAddress.getByName("8.8.8.8"),InetAddress.getByName("1.1.1.1"));}
    @Test public void dnsOnlyNeverStartsSocketProbes()throws Exception{
        Probes probes=new Probes();
        String report=NetworkDiagnostics.run("https://example.org/?token=secret",h->{try{return dualStack();}catch(Exception e){throw new UnknownHostException();}},NetworkDiagnostics.Mode.DNS,probes);
        assertTrue(probes.attempts.isEmpty());assertTrue(report.contains("8.8.8.8"));assertTrue(report.contains("2606:4700"));
        assertFalse(report.contains("token=secret"));assertTrue(report.contains("DNS 测试"));
    }
    @Test public void familyTestsProbeEverySelectedVettedAddress()throws Exception{
        Probes probes=new Probes();
        NetworkDiagnostics.run("https://example.org/",h->{try{return dualStack();}catch(Exception e){throw new UnknownHostException();}},NetworkDiagnostics.Mode.IPV4,probes);
        assertEquals(Arrays.asList("TCP 8.8.8.8","TLS 8.8.8.8","HTTPS 8.8.8.8","TCP 1.1.1.1","TLS 1.1.1.1","HTTPS 1.1.1.1"),probes.attempts);
    }
    @Test public void independentStageAndRepositoryModesHaveSeparateProbes()throws Exception{
        for(NetworkDiagnostics.Mode mode:new NetworkDiagnostics.Mode[]{NetworkDiagnostics.Mode.TCP,NetworkDiagnostics.Mode.TLS,NetworkDiagnostics.Mode.HTTPS,NetworkDiagnostics.Mode.REPOSITORY}){
            Probes probes=new Probes();NetworkDiagnostics.run("https://example.org/data.json",h->Collections.singletonList(InetAddress.getByName("8.8.8.8")),mode,probes);
            assertEquals(Collections.singletonList((mode==NetworkDiagnostics.Mode.REPOSITORY?"仓库":mode.label.split(" ")[0])+" 8.8.8.8"),probes.attempts);
        }
    }
    @Test public void blockedAnswersAreExcludedBeforeAnyProbe()throws Exception{
        Probes probes=new Probes();NetworkDiagnostics.run("https://example.org/",h->Arrays.asList(InetAddress.getByName("198.18.0.10"),InetAddress.getByName("8.8.8.8")),NetworkDiagnostics.Mode.TCP,probes);
        assertEquals(Collections.singletonList("TCP 8.8.8.8"),probes.attempts);
    }
    @Test public void reportsUnsafeDnsWithoutAttemptingTcpTlsOrHttp()throws Exception{
        String report=NetworkDiagnostics.run("https://example.org/source.json",
            host->Collections.singletonList(InetAddress.getByName("192.168.1.7")));
        assertTrue(report.contains("192.168.1.7 安全拦截"));
        assertTrue(report.contains("SSRF 防护"));
        assertFalse(report.contains("TCP 192.168.1.7"));
        assertFalse(report.contains("HTTPS HTTP"));
        assertFalse(report.contains("IPv4 TLS"));
        assertFalse(report.contains("IPv6 TLS"));
    }
    @Test public void reportsDnsFailureAndElapsedTime()throws Exception{
        String report=NetworkDiagnostics.run("https://example.org/source.json",host->{throw new UnknownHostException("no address");});
        assertTrue(report.contains("DNS 解析失败"));
        assertTrue(report.contains("DNS 耗时"));
        assertTrue(report.contains("UnknownHostException"));
        assertFalse(report.contains("TCP "));
    }
    @Test public void diagnosticsRejectsInvalidSchemeBeforeDns(){
        assertThrows(Source.Invalid.class,()->NetworkDiagnostics.run("http://example.org/source.json",host->{
            fail("DNS must not run for cleartext HTTP");return Collections.emptyList();
        }));
    }
    @Test public void parserReportsRealSourceDocumentCount()throws Exception{
        assertTrue(NetworkDiagnostics.parseJson(Demo.json).contains("1 条"));
        assertThrows(Source.Invalid.class,()->NetworkDiagnostics.parseJson("<html>not JSON</html>"));
    }
}
