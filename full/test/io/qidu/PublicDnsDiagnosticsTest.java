// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import org.junit.Test;
import static org.junit.Assert.*;

public class PublicDnsDiagnosticsTest {
    @Test public void parsesPublicAAndAaaaWithoutReturningCnameAsAnAddress()throws Exception{
        String a=PublicDnsDiagnostics.parse("{\"Status\":0,\"Answer\":[{\"type\":5,\"data\":\"cdn.example.org.\"},{\"type\":1,\"data\":\"151.101.1.229\"}]}",1);
        assertTrue(a,a.contains("151.101.1.229 公网允许"));
        assertFalse(a,a.contains("cdn.example.org"));
        String aaaa=PublicDnsDiagnostics.parse("{\"Status\":0,\"Answer\":[{\"type\":28,\"data\":\"2a04:4e42::485\"}]}",28);
        assertTrue(aaaa,aaaa.contains("公网允许"));
        assertTrue(aaaa,aaaa.contains("2a04:4e42"));
    }
    @Test public void classifiesEveryReturnedAddressAndRejectsReservedTargets()throws Exception{
        String report=PublicDnsDiagnostics.parse("{\"Status\":0,\"Answer\":[{\"type\":1,\"data\":\"8.8.8.8\"},{\"type\":1,\"data\":\"198.18.0.10\"},{\"type\":1,\"data\":\"127.0.0.1\"}]}",1);
        assertTrue(report,report.contains("8.8.8.8 公网允许"));
        assertTrue(report,report.contains("198.18.0.10 安全拦截"));
        assertTrue(report,report.contains("127.0.0.1 安全拦截"));
    }
    @Test public void emptyDnsAndNxdomainRemainDistinct()throws Exception{
        assertTrue(PublicDnsDiagnostics.parse("{\"Status\":0}",1).contains("未返回 A 记录"));
        assertTrue(PublicDnsDiagnostics.parse("{\"Status\":3}",1).contains("NXDOMAIN"));
        assertTrue(PublicDnsDiagnostics.parse("{\"Status\":2}",28).contains("状态码 2"));
    }
    @Test public void malformedOrNonNumericAddressesCannotTriggerSystemResolution(){
        for(String body:new String[]{"<html>error</html>","{}","{\"Status\":0,\"Answer\":[{\"type\":1,\"data\":\"localhost\"}]}",
            "{\"Status\":0,\"Answer\":[{\"type\":28,\"data\":\"example.org\"}]}",
            "{\"Status\":0,\"Answer\":[{\"type\":1,\"data\":\"256.1.1.1\"}]}",
            "{\"Status\":0,\"Answer\":[{\"type\":28,\"data\":\"fe80::1%wlan0\"}]}"})
            assertThrows(body,Source.Invalid.class,()->PublicDnsDiagnostics.parse(body,body.contains("\"type\":28")?28:1));
    }
}
