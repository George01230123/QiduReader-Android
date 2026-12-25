package io.qidu;

import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.junit.Test;
import static org.junit.Assert.*;

/** Synthetic fixtures, independent of live website availability. */
public class RuleCompatibilityTest {
    @Test public void selectorChainWithoutExtractionUsesFieldDefault()throws Exception{
        Source.Rule list=new Source.Rule("class.books@tag.a", "href");
        assertEquals("/book",list.value(Jsoup.parse("<div class=books><a href='/book'>书名</a></div>"),false));
        assertEquals(2,new Source.Rule("class.books@tag.a", "").all(Jsoup.parse("<div class=books><a>A</a><a>B</a></div>")).size());
    }
    @Test public void literalCleanupPreservesCase()throws Exception{
        Source.Rule rule=new Source.Rule("p@TEXT##Read APP", "text");
        assertEquals("正文",rule.value(Jsoup.parse("<p>正文Read APP</p>"),false));
    }
    @Test public void chapterCleanupAppliesWithoutLosingParagraphs()throws Exception{
        JSONObject raw=new JSONObject(Demo.json);
        raw.getJSONObject("ruleContent").put("content","article@text##Read APP");
        String text=new Source(raw).downloadText("https://sample.qidu.invalid/1",url->Jsoup.parse(
            "<article><p>雨停以后，树叶还在滴水。Read APP</p><p>少年回头，看见灯塔的光。</p></article>",url));
        assertFalse(text.contains("Read APP"));
        assertTrue(text.contains("滴水。\n少年"));
    }
    @Test public void unsafeOrUnknownExtractionStillRejected(){
        for(String rule:new String[]{"class.books@js:evil", "class.books@unknown", "p@text##(a+)+"})
            assertThrows(Source.Invalid.class,()->new Source.Rule(rule,"text"));
    }
    @Test public void legacyIndexesReferToMatchesRatherThanSiblingPositions()throws Exception{
        org.jsoup.nodes.Document page=Jsoup.parse("<header>页眉</header><div class=books><span>说明</span><a href='/first'>第一本</a><a href='/second'>第二本</a></div><div class=books><a>其他</a></div>");
        assertEquals("/second",new Source.Rule("class.books.0@tag.a.1@href","href").value(page,false));
        assertEquals(2,new Source.Rule("class.books.0@tag.a","text").all(page).size());
    }
}
