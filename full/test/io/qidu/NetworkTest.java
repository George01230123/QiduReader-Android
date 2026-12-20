package io.qidu;
import org.junit.Test;
import static org.junit.Assert.*;
import java.net.*;
import java.util.*;
public class NetworkTest {
    @Test public void public192AndMappedV4()throws Exception{
        assertTrue(Source.allowed(InetAddress.getByName("192.0.3.1")));
        byte[] bytes=new byte[16];bytes[10]=bytes[11]=-1;bytes[12]=8;bytes[15]=1;
        assertTrue(Source.allowed(Inet6Address.getByAddress(null,bytes,-1)));
        bytes[12]=127;
        assertFalse(Source.allowed(Inet6Address.getByAddress(null,bytes,-1)));
    }
    @Test public void specialRanges()throws Exception{
        for(String ip:new String[]{"192.0.0.1","192.0.2.1","198.18.0.1","3fff::1","2002::1","2001:db8::1","fc00::1","fe80::1"})
            assertFalse(ip,Source.allowed(InetAddress.getByName(ip)));
    }
    @Test public void mixedAnswersOnlyDialPublicAddresses()throws Exception{
        InetAddress v4=InetAddress.getByName("185.199.108.153"),v6=InetAddress.getByName("2606:50c0:8000::153");
        InetAddress fake=InetAddress.getByName("198.18.0.2");
        assertEquals(Arrays.asList(v6,v4),Repository.filter(Arrays.asList(fake,v6,v4,v4),null));
        assertThrows(Repository.Blocked.class,()->Repository.filter(Arrays.asList(fake,InetAddress.getLoopbackAddress()),null));
        assertThrows(UnknownHostException.class,()->Repository.filter(Collections.emptyList(),null));
    }
    @Test public void distinguishDnsAndBlockedWithTrace(){
        String url="https://legado.aoaostar.com/sources/example.json";
        Repository dns=new Repository(h->{throw new UnknownHostException(h);});
        Repository.Failure failure=assertThrows(Repository.Failure.class,()->dns.load(url));
        assertTrue(failure.details,failure.getMessage().contains("DNS 解析失败"));
        assertTrue(failure.details.contains(url)&&failure.details.contains("DNS 耗时"));
        Repository blocked=new Repository(h->List.of(InetAddress.getByName("198.18.0.1")));
        Repository.Failure denied=assertThrows(Repository.Failure.class,()->blocked.load(url));
        assertTrue(denied.details,denied.getMessage().contains("安全策略"));
        assertTrue(denied.details.contains("IPv4 198.18.0.1 安全拦截"));
    }
    @Test public void sameOriginOnlyAndLimited()throws Exception{
        okhttp3.HttpUrl base=Repository.address("https://example.org/a");
        assertEquals("https://example.org/b",Repository.redirect(base,"/b",0).toString());
        for(String bad:new String[]{"http://example.org","//other.org","https://127.0.0.1/","https://example.org:8443/","file:///tmp/x"})
            assertThrows(Source.Invalid.class,()->Repository.redirect(base,bad,1));
        assertThrows(Source.Invalid.class,()->Repository.redirect(base,"/a",3));
        assertThrows(Source.Invalid.class,()->Repository.address("not a url"));
    }
    @Test public void offlineTimeoutAndTlsAreDistinct(){
        assertTrue(Repository.explain(new NoRouteToHostException()).contains("网络不可达"));
        assertTrue(Repository.explain(new SocketTimeoutException()).contains("超时"));
        assertTrue(Repository.explain(new Repository.DnsTimeout()).contains("DNS 解析超时"));
        assertTrue(Repository.explain(new javax.net.ssl.SSLPeerUnverifiedException("bad")).contains("证书"));
    }
}
