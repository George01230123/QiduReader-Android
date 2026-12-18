// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;
import org.junit.Test;
import static org.junit.Assert.*;
import org.json.*;
import java.net.*;
import java.io.*;

public class SourceTest {
    Source source() throws Exception{return new Source(new JSONObject(Demo.json));}
    @Test public void searchToChapter()throws Exception{
        Source s=source();
        JSONArray hits=s.rows(s.query("雨停"),false);
        assertEquals("雨停以后",hits.getJSONObject(0).getString("name"));
        JSONArray chapters=s.rows(hits.getJSONObject(0).getString("url"),true);
        assertEquals(3,chapters.length());
        String body=s.text(chapters.getJSONObject(0).getString("url"));
        assertTrue(body.contains("\n“往海边"));
        assertFalse(body.contains("<p>"));
        assertThrows(Source.Invalid.class,()->s.rows(s.query("missing"),false));
    }
    @Test public void hostBoundary()throws Exception{
        Source s=source();
        for(String bad:new String[]{"http://example.org","https://localhost","https://[::1]","https://127.0.0.1","https://example.org:8443","https://user@example.org"})
            assertThrows(Source.Invalid.class,()->Source.url(bad,null));
        for(String bad:new String[]{"//other.example/book","file:///abc","javascript:foo","https://sample.qidu.invalid.evil.example"})
            assertThrows(Source.Invalid.class,()->s.resolve(s.query("a"),bad));
        assertTrue(s.query("a&x=#").endsWith("a%26x%3D%23"));
    }
    @Test public void rejectLocal()throws Exception{
        for(String ip:new String[]{"127.0.0.1","169.254.169.254","172.16.1.1","192.168.1.1","10.0.0.1","100.64.0.1","::1","fc00::2","fe80::1","::ffff:127.0.0.1","2001:db8::1","2002:7f00:1::"})
            assertFalse(ip,Source.allowed(InetAddress.getByName(ip)));
        assertTrue(Source.allowed(InetAddress.getByName("8.8.8.8")));
        assertTrue(Source.allowed(InetAddress.getByName("2001:4860:4860::8888")));
    }
    @Test public void rejectUnsupported()throws Exception{
        for(String key:new String[]{"jsLib","header","loginUrl"})
            assertThrows(Source.Invalid.class,()->new Source(new JSONObject(Demo.json).put(key,"test")));
        for(String bad:new String[]{"@js:abc","a:matches(.*)","a@href##abc","<js>abc</js>"})
            assertThrows(Source.Invalid.class,()->new Source.Rule(bad,"text"));
        assertThrows(Source.Invalid.class,()->Source.read(new ByteArrayInputStream(new byte[33]),32));
    }
}