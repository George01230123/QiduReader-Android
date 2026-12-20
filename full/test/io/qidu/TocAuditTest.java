package io.qidu;

import org.json.*;
import org.jsoup.Jsoup;
import org.junit.Test;
import static org.junit.Assert.*;
import io.qidu.Library.Catalog;

public class TocAuditTest {
    static JSONArray rows(String host,String... names)throws Exception{
        JSONArray rows=new JSONArray();
        for(int i=0;i<names.length;i++)rows.put(new JSONObject().put("name",names[i]).put("url","https://"+host+"/"+i));
        return rows;
    }
    static TocAudit audit(String... names)throws Exception{return TocAudit.analyze(rows("a.example",names));}
    @Test public void formats(){
        for(String name:new String[]{"第46章","46章 标题","第四十六章","章节46","0046","Chapter 46","卷一 第46章","第四十六节","第二卷 第四十六回"})
            assertEquals(name,46,TocAudit.number(name));
        for(String name:new String[]{"序章","前言","番外 第46章","后记","归来46年","2026年","在第46章里","第一，第一！求三江票！！"})
            assertEquals(name,-1,TocAudit.number(name));
        assertEquals(12456,TocAudit.number("第一万二千四百五十六节"));
    }
    @Test public void guZhenRenDelayed47KeepsOriginalLink()throws Exception{
        JSONArray input=new JSONArray();
        for(int i=1;i<=45;i++)input.put(new JSONObject().put("name","第"+i+"节").put("url","https://a.example/c"+i));
        JSONArray tail=rows("a.example","第四十六节","第一，第一！求三江票！！","第四十八节","第四十九节","第五十节","第五十一节","第四十七节","第五十二节");
        for(int i=0;i<tail.length();i++)input.put(tail.get(i));
        TocAudit result=TocAudit.analyze(input);
        assertEquals(0,result.missing);assertEquals(1,result.moved);
        assertEquals("第四十七节",result.rows.getJSONObject(47).getString("name"));
        assertEquals("https://a.example/6",result.rows.getJSONObject(47).getString("url"));
        assertEquals(53,result.rows.length());assertEquals("第四十八节",result.rows.getJSONObject(48).getString("name"));
    }
    @Test public void multipleVolumesAndExtras()throws Exception{
        assertEquals("A",audit("序章","卷一 第1章","第2章","番外","卷二 第1章","第2章","后记").grade);
        assertEquals("A",audit("第1章","第2章","第3章","第1章","第2章").grade);
        assertEquals("A",audit("第1章","Chapter 2","第三节","章节4","0005").grade);
        assertEquals("B",audit("第1章","第3章").grade);
        assertEquals(3,audit("第1章","第5章").missing);
        assertEquals("C",audit("第1章","第5章").grade);
        assertEquals(1,audit("番外","番外").duplicates);
        TocAudit same=audit("第1章 雨","第1章 雨","第2章");
        assertEquals(3,same.rows.length());assertEquals(1,same.duplicates);
        assertEquals(1,audit("第1章","第4章","第3章","第4章").missing);
    }
    @Test public void paginationAndBrokenItems()throws Exception{
        Source s=CompleteCatalogTest.source();
        TocAudit a=s.inspect(CompleteCatalogTest.BOOK,url->Jsoup.parse(url.endsWith("2")?
            CompleteCatalogTest.chapter(2)+CompleteCatalogTest.chapter(3):
            CompleteCatalogTest.chapter(1)+CompleteCatalogTest.chapter(2)+"<a class=chapter href='#'>无效</a><a class=more href='/book2'>更多</a>"));
        assertEquals("C",a.grade);assertEquals(3,a.rows.length());assertEquals(1,a.duplicates);assertEquals(1,a.malformed);
        assertThrows(Source.Invalid.class,()->s.inspect(CompleteCatalogTest.BOOK,url->Jsoup.parse("<a class=chapter href='#'>坏链接</a>")));
    }
    @Test public void partialTransportWarnsButKeepsAvailableRows()throws Exception{
        TocAudit a=CompleteCatalogTest.source().inspect(CompleteCatalogTest.BOOK,url->{
            if(url.endsWith("2"))throw new java.net.SocketTimeoutException();
            return Jsoup.parse(CompleteCatalogTest.chapter(1)+"<a class=more href='/book2'>下一页</a>");
        });
        assertEquals("C",a.grade);assertEquals(1,a.rows.length());
    }
    @Test public void validateSixThousandHtmlRows()throws Exception{
        StringBuilder html=new StringBuilder();
        for(int i=1;i<=6000;i++)html.append(CompleteCatalogTest.chapter(i));
        assertEquals(6000,CompleteCatalogTest.pages(html.toString(),null).length());
    }
    @Test public void largeCatalog()throws Exception{
        JSONArray rows=new JSONArray();
        for(int i=1;i<=6000;i++)rows.put(new JSONObject().put("name","第"+i+"章").put("url","https://a.example/"+i));
        TocAudit result=TocAudit.analyze(rows);
        assertEquals(6000,result.normal());assertEquals("A",result.grade);
    }
    static Catalog book(String host,String... names)throws Exception{
        return new Catalog("同书","https://"+host+"/book",rows(host,names),host).metadata("","同一作者");
    }
    @Test public void repairNeedsBothAnchorsAndTitle()throws Exception{
        Catalog a=book("a.example","第1章 初见","第3章 归来");
        Catalog b=book("b.example","第一节 初见","第二节 远行","第三节 归来");
        JSONArray repaired=TocRepair.merge(a,b);
        assertEquals(3,repaired.length());assertEquals("b.example",repaired.getJSONObject(1).getString("originSource"));
        assertEquals("第二节 远行",repaired.getJSONObject(1).getString("name"));
        assertEquals(2,TocRepair.merge(a,b.metadata("","另一作者")).length());
        assertEquals(2,TocRepair.merge(a,book("b.example","第1章 初见","第2章 远行","第3章 不同")).length());
        assertEquals(2,TocRepair.merge(a,book("b.example","第1章 初见","第2章","第3章 归来")).length());
        Catalog saved=new Catalog(a.title,a.url,repaired,a.sourceId);
        assertEquals(3,TocRepair.retain(saved,a.rows).length());
    }
}
