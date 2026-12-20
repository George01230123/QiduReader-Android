// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.io.IOException;
import org.json.JSONArray;
import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.junit.Test;
import static org.junit.Assert.*;

public class CompleteCatalogTest {
    static final String BOOK="https://sample.qidu.invalid/book";
    static Source source()throws Exception{
        JSONObject rules=new JSONObject(Demo.json);
        rules.getJSONObject("ruleToc").put("nextTocUrl","a.more@href");
        rules.getJSONObject("ruleSearch").put("coverUrl","img@src");
        return new Source(rules);
    }
    static String chapter(int n){
        return "<a class=chapter href='/"+n+"'>第"+n+"章</a>";
    }
    static JSONArray pages(String first,String second)throws Exception{
        return source().rows(BOOK,true,true,url->{
            if(BOOK.equals(url))return Jsoup.parse(first);
            if((BOOK+"2").equals(url)&&second!=null)return Jsoup.parse(second);
            throw new IOException("分页无法读取");
        });
    }
    @Test public void fullDemoRetainsRealChapters()throws Exception{
        Source s=source();
        JSONArray rows=s.completeRows(BOOK);
        assertEquals(3,rows.length());
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i);
            Source.validateChapter(row.getString("name"),s.text(row.getString("url")));
        }
    }
    @Test public void followsExplicitAndImplicitNextLinksAndMergesOverlap()throws Exception{
        for(String next:new String[]{"<nav><a class=more href='/book2'>更多</a></nav>","<a href='/book2'>下一页</a>"}){
            JSONArray rows=pages(chapter(3)+chapter(2)+next,chapter(2)+chapter(1));
            assertEquals(3,rows.length());
            assertEquals("第1章",rows.getJSONObject(0).getString("name"));
            assertEquals("第3章",rows.getJSONObject(2).getString("name"));
        }
    }
    @Test public void rejectsPartialTablesInsteadOfReturningTheFirstPage()throws Exception{
        String first=chapter(1)+"<a class=more href='/book2'>更多</a>";
        for(String second:new String[]{null,"",chapter(1),chapter(3),chapter(2)+"<a class=more href='/book'>更多</a>"}){
            assertThrows(Source.Invalid.class,()->pages(first,second));
        }
        for(String extra:new String[]{"<a class=more href='https://other.example/test'>更多</a>",
            "<a class=chapter href='#'>第2章</a>","<button>展开全部章节</button>"}){
            assertThrows(Source.Invalid.class,()->pages(chapter(1)+extra,null));
        }
    }
    @Test public void parsesLargeHtmlCatalogsWithoutTruncation()throws Exception{
        for(int count:new int[]{100,1000,5000}){
            StringBuilder html=new StringBuilder();
            for(int i=1;i<=count;i++)html.append(chapter(i));
            JSONArray rows=pages(html.toString(),null);
            assertEquals(count,rows.length());
            assertEquals("第"+count+"章",rows.getJSONObject(count-1).getString("name"));
        }
    }
    @Test public void rejectsGapsAndConflictingChapterLinks()throws Exception{
        assertThrows(Source.Invalid.class,()->pages("<span>共 3 章</span>"+chapter(1)+chapter(2),null));
        assertThrows(Source.Invalid.class,()->pages(chapter(2)+chapter(3),null));
        assertThrows(Source.Invalid.class,()->pages(chapter(1)+chapter(2).replace("/2","/1"),null));
        assertThrows(Source.Invalid.class,()->pages(chapter(1)+chapter(3).replace("第3","第三"),null));
        assertThrows(Source.Invalid.class,()->pages(chapter(1)+"<div class=pagination><a href='/2'>2</a></div>",null));
        StringBuilder html=new StringBuilder();
        String[] chinese={"一","二","三","四","五","六","七","八","九","十","十一"};
        for(int n=1;n<=11;n++)html.append(chapter(n).replace("第"+n,"第"+chinese[n-1]));
        assertEquals(11,pages(html.toString(),null).length());
    }
    @Test public void acceptsOnlySameHostCovers()throws Exception{
        JSONArray hits=source().rows(BOOK,false,false,url->Jsoup.parse(
            "<div class=book><a href=/b>甲</a><img src=/pic></div>"+
            "<div class=book><a href=/c>乙</a><img src=https://other.example/pic></div>"));
        assertEquals("https://sample.qidu.invalid/pic",hits.getJSONObject(0).getString("cover"));
        assertFalse(hits.getJSONObject(1).has("cover"));
    }
    @Test public void rejectsMalformedBodiesAndTitles(){
        for(String body:new String[]{" ","第一章","只有半句","404 Not Found: this page is missing",
                "下载我们的 APP 免费阅读更多精彩内容","正文乱码\ufffd\ufffd\ufffd无法正常阅读","正文中断在这里，请点击下一页继续阅读"}){
            assertThrows(Source.Invalid.class,()->Source.validateChapter("第一章",body));
        }
        assertThrows(Source.Invalid.class,()->Source.validateChapter("安全验证",Demo.scenes[0]));
    }
    @Test public void followsOnlyChapterPagesAndStopsAtANewChapter()throws Exception{
        JSONObject rules=new JSONObject(Demo.json);
        rules.getJSONObject("ruleContent").put("nextContentUrl","a.next@href");
        Source s=new Source(rules);
        String first="<article><p>开头</p></article><a class=next href=/book2>继续</a>";
        String second="<article><p>结束</p></article><a class=next href=/book3>下一章</a>";
        String body=s.downloadText(BOOK,url->Jsoup.parse(BOOK.equals(url)?first:second));
        assertEquals("开头\n结束\n",body);
        assertThrows(Source.Invalid.class,()->s.downloadText(BOOK,url->Jsoup.parse(first)));
        assertThrows(Source.Invalid.class,()->s.downloadText(BOOK,url->Jsoup.parse(first.replace("/book2","//other.example/2"))));
        assertEquals("结束\n",source().downloadText(BOOK,url->Jsoup.parse(second.replace("class=next","rel=next"))));
    }
}
