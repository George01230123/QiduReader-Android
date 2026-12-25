// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;
import org.junit.Test;
import static org.junit.Assert.*;
import org.json.*;
import java.net.*;
import java.io.*;
import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;

public class SourceTest {
    Source source() throws Exception{return new Source(new JSONObject(Demo.json));}
    @Test public void cancellingOneRequestGroupLeavesUnrelatedCallsAlone() throws Exception {
        OkHttpClient client=new OkHttpClient();
        Call scoped=client.newCall(new Request.Builder().url("https://example.org/a").build());
        Call unrelated=client.newCall(new Request.Builder().url("https://example.org/b").build());
        Class<?> type;
        try{type=Class.forName("io.qidu.Source$CallGroup");}
        catch(ClassNotFoundException missing){fail("request-scoped cancellation group is missing");return;}
        Object group=type.getDeclaredConstructor().newInstance();
        type.getDeclaredMethod("add",Call.class).invoke(group,scoped);
        type.getDeclaredMethod("cancel").invoke(group);
        assertTrue(scoped.isCanceled());
        assertFalse(unrelated.isCanceled());
    }
    @Test public void searchToChapter()throws Exception{
        Source s=source();
        JSONArray hits=s.rows(s.query("雨停"),false);
        assertEquals("雨停以后",hits.getJSONObject(0).getString("name"));
        assertEquals(s.id,hits.getJSONObject(0).getString("sourceId"));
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
        for(String bad:new String[]{"@js:abc","a:matches(.*)","a@href##(abc)","<js>abc</js>"})
            assertThrows(Source.Invalid.class,()->new Source.Rule(bad,"text"));
        assertThrows(Source.Invalid.class,()->Source.read(new ByteArrayInputStream(new byte[33]),32));
    }

    @Test public void legadoCssCanMatchTheSelectedElementItself()throws Exception{
        Source.Rule self=new Source.Rule("class.book@text","text");
        org.jsoup.nodes.Element card=org.jsoup.Jsoup.parse(
            "<div class='book'>雨停以后</div>").selectFirst(".book");
        assertEquals("雨停以后",self.value(card,false));

        Source.Rule href=new Source.Rule("a@href","href");
        org.jsoup.nodes.Element link=org.jsoup.Jsoup.parse(
            "<a href='/chapter'>第一章</a>").selectFirst("a");
        assertEquals("/chapter",href.value(link,true));
    }

    @Test public void sourceRulesApplyOnlyLiteralLegadoRemovalSuffixes()throws Exception{
        Source.Rule rule=new Source.Rule("tag.p@text##作者：", "text");
        org.jsoup.nodes.Document page=org.jsoup.Jsoup.parse("<p>作者：林海</p>");
        assertEquals("林海",rule.value(page,false));
        assertThrows(Source.Invalid.class,()->new Source.Rule("tag.p@text##(a+)+", "text"));
    }

    @Test public void legadoRuleSuffixesExtractTextAndOwnText()throws Exception{
        org.jsoup.nodes.Element node=org.jsoup.Jsoup.parse(
            "<div class='book'><span>书名</span><b>作者</b>简介</div>").selectFirst(".book");
        assertEquals("书名作者简介",new Source.Rule("div.book@text","text").value(node,false));
        assertEquals("简介",new Source.Rule("div.book@ownText","text").value(node,false));
        assertEquals("<span>书名</span><b>作者</b>简介",
            new Source.Rule("div.book@html","text").value(node,false));
    }

    @Test public void bodyRulesApplyLegadoOwnTextAndHtmlExtraction() throws Exception {
        String chapter = "https://sample.qidu.invalid/0";
        Source ownText = new Source(new JSONObject(Demo.json).put("ruleContent",
            new JSONObject().put("content", "@css:article p@ownText")));
        String own = ownText.text(chapter);
        assertTrue(own.contains("小满到站的时候"));
        assertFalse(own.contains("<p>"));

        Source html = new Source(new JSONObject(Demo.json).put("ruleContent",
            new JSONObject().put("content", "@css:article p@html")));
        String extractedHtml = html.text(chapter);
        assertTrue(extractedHtml.contains("雨停得很快"));
        assertFalse(extractedHtml.contains("<p>"));
    }

    @Test public void cssAllIncludesTheMatchedRootElementOnce() throws Exception {
        org.jsoup.nodes.Element root = org.jsoup.Jsoup.parse("<div class='book'>root <span>child</span></div>")
            .selectFirst(".book");
        org.jsoup.select.Elements matches = new Source.Rule(".book", "").all(root);
        assertEquals(1, matches.size());
        assertSame(root, matches.get(0));
    }
}
