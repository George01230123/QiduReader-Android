// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.net.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class NetworkDiagnosticsTest {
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
