package io.qidu;
import org.jsoup.*;import org.jsoup.nodes.*;
import org.json.*;import org.junit.Test;import static org.junit.Assert.*;
public class LegadoSelectorExpansionTest {
 @Test public void mixedCssAndBareTagChainsUseMatchIndexesNotSiblingIndexes()throws Exception{
  Document doc=Jsoup.parse("<div id=books><p>说明</p><dl><a href='/one'>甲</a><span>X</span><a href='/two'>乙</a></dl><dl><a href='/three'>丙</a></dl></div>");
  assertEquals("/two",new Source.Rule("#books@dl.0@a.-1@href","href").value(doc,true));
  assertEquals(2,new Source.Rule("#books@dl!0@a","").all(Jsoup.parse("<div id=books><dl/><dl><a>A</a><a>B</a></dl></div>")).size());
 }
 @Test public void attributesTextSelectorsAndNegativeIndexesAreSupported()throws Exception{
  Document doc=Jsoup.parse("<meta property='og:novel:book_name' content='雨停以后'><img alt='雨停以后'><span>甲</span><span>乙</span><a href='/next'>下一页</a>");
  assertEquals("雨停以后",new Source.Rule("[property$=book_name]@content","text").value(doc,false));
  assertEquals("雨停以后",new Source.Rule("img@alt","text").value(doc,false));
  assertEquals("乙",new Source.Rule("span.-1@text","text").value(doc,false));
  assertEquals("/next",new Source.Rule("text.下一页@href","href").value(doc,true));
 }
 @Test public void unusedMetadataScriptDoesNotDisableCoreRulesButActiveScriptDoes()throws Exception{
  JSONObject raw=new JSONObject(Demo.json);raw.getJSONObject("ruleSearch").put("lastChapter","@js:result.replace(/x/g,'')");
  assertNotNull(new Source(raw));assertEquals(raw.toString(),new Source(raw).raw);
  raw.getJSONObject("ruleSearch").put("bookUrl","@js:java.get() ");assertThrows(Source.Invalid.class,()->new Source(raw));
 }
 @Test public void oversizedChainsAndExecutableSelectorsRemainRejected(){
  for(String rule:new String[]{"a@js:evil","a:matches((a+)+)","a@unknown","p@text##(a+)+","div@".repeat(10)+"a@text"})assertThrows(Source.Invalid.class,()->new Source.Rule(rule,"text"));
 }
}
