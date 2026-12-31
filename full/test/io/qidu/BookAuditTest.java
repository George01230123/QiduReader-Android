package io.qidu;

import java.io.File;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class BookAuditTest {
    @Test public void embeddedHeadingNeedsMatchingNeighbors(){
        String old="第九节：山";
        assertEquals("第十节：风",BookAudit.firstLine("\u00a0　 第十节：风\n段落内容"));
        assertTrue(BookAudit.correction(old,old,"第十一节：雨","第十节：风"));
        assertFalse(BookAudit.correction(old,old,"第十二节：雨","第十节：风"));
        assertFalse(BookAudit.correction("第八节：云",old,"第十一节：雨","第十节：风"));
        assertFalse(BookAudit.correction(old,old,"第十一节：雨","第十节："));
        assertFalse(AuditPanel.key(old).isEmpty());
    }
    @Test public void independentNumberReviewPreservesIdentityAndDetectsNewGaps()throws Exception{
        Library.Catalog c=DownloadQueueTest.catalog(8);
        int[] nums={10,12,13,14,17,16,17,18};
        java.util.Set<Integer> ok=new java.util.HashSet<>();
        for(int i=0;i<nums.length;i++){
            c.rows.getJSONObject(i).put("name","第"+nums[i]+"节：风雨"+i);ok.add(i);
        }
        NumberReview review=new NumberReview();
        review.inspect(c,ok);
        assertEquals(2,review.changes.size());
        String orig=c.rows.toString();
        review.apply(c.rows,false);
        assertEquals("第十五节：风雨4",c.name(4));
        assertEquals("第17节：风雨4",BookAudit.proofName(c,4));
        TocAudit checked=TocAudit.analyze(c.rows);
        assertEquals(0,checked.missing);assertEquals(0,checked.duplicates);
        assertEquals(1,checked.confirmed);assertEquals(1,checked.renumbered);
        JSONArray changed=new JSONArray(c.rows.toString());
        changed.getJSONObject(0).put("url","https://example.org/new");
        assertEquals(1,TocAudit.analyze(changed).missing);
        review.apply(c.rows,true);assertEquals(orig,c.rows.toString());
        ok.remove(1);ok.remove(4);
        NumberReview incomplete=new NumberReview();incomplete.inspect(c,ok);
        assertTrue(incomplete.changes.isEmpty());
        assertEquals("三百二十一",NumberReview.numeral(321));
        assertEquals("五百二十一",NumberReview.numeral(521));
        assertEquals("七百四十一",NumberReview.numeral(741));
    }
    @Test public void inlineTitleDoesNotChangeBody(){
        String old="第十五节：初晴！",fixed="第十一节：初晴！";
        assertEquals(fixed+"\n"+old,NumberReview.heading(old+"\n"+old,old,fixed).toString());
        assertEquals(fixed,NumberReview.heading(old,old,fixed).toString());
        assertEquals(old+"风",NumberReview.heading(old+"风",old,fixed).toString());
    }
    @Test public void noticesRemainDistinct()throws Exception{
        Library.Catalog c=DownloadQueueTest.catalog(2);
        for(int i=0;i<2;i++)c.rows.getJSONObject(i).put("name","今天无更");
        TocAudit t=TocAudit.analyze(c.rows);
        assertEquals(1,t.notices);assertEquals(0,t.duplicates);assertEquals(2,t.rows.length());
        c.rows.getJSONObject(1).put("url",c.rows.getJSONObject(0).getString("url"));
        assertEquals(1,TocAudit.analyze(c.rows).duplicates);
    }
    @Test public void comparesThroughoutChapter(){
        String head="共同开场".repeat(80);
        String body=head+"后续内容".repeat(100);
        assertTrue(BookAudit.agrees(body,BookAudit.normalize(body+"！")));
        assertFalse(BookAudit.agrees(body,head+"无关文字".repeat(100)));
        assertFalse(BookAudit.agrees(body,head));
    }
    @Test public void requireBothAnchorsForDifferentSubtitle()throws Exception{
        Library.Catalog c=DownloadQueueTest.catalog(3),other=DownloadQueueTest.catalog(3);
        for(int i=0;i<3;i++){
            c.rows.getJSONObject(i).put("name","第"+(i+1)+"章：风雨"+i);
            other.rows.getJSONObject(i).put("name",c.name(i));
        }
        other.rows.getJSONObject(1).put("name","第二章：别名");
        assertEquals(1,AuditPanel.candidate(c,1,other,AuditPanel.index(other)));
        other.rows.getJSONObject(2).put("name","第四章：变更");
        assertEquals(-1,AuditPanel.candidate(c,1,other,AuditPanel.index(other)));
    }
    @Test public void foldRequiresVerifiedTailAndPreservesOriginal()throws Exception{
        String note="明天将会加更，请各位读者留意更新通知。\n";
        String tail="春天的山川铺满了盛开的野花，雨水渐渐停下来了。".repeat(25);
        assertEquals(note.length(),NoticeAudit.boundary(note+tail,java.util.List.of(BookAudit.normalize(tail))));
        assertEquals(-1,NoticeAudit.boundary(note+tail,java.util.List.of("不同内容")));
        Library lib=new Library(RuntimeEnvironment.getApplication());
        try{
            Library.Catalog c=DownloadQueueTest.catalog(1);
            lib.saveChapter(c,0,null,note+tail,c.sourceId,false);
            File dir=new File(lib.root,c.ids.get(0));
            Book b=Book.open(dir);
            int length=b.length;
            NoticeAudit.apply(b,note.length()+":"+Library.key(note+tail),c.name(0));
            assertTrue(b.length<length);
            b.close();
            b=Book.open(dir);assertEquals(length,b.length);b.close();
        }finally{lib.close();}
    }
    @Test public void correctedNameKeepsCacheAndIdentity()throws Exception{
        Library lib=new Library(RuntimeEnvironment.getApplication());
        try{
            Library.Catalog c=DownloadQueueTest.catalog(3);
            c.rows.getJSONObject(0).put("name","第九节：山");
            c.rows.getJSONObject(1).put("name","第九节：山");
            c.rows.getJSONObject(2).put("name","第十一节：雨");
            lib.store(c);
            lib.saveChapter(c,1,null,"　　第十节：风\n"+"山中日落".repeat(100),c.sourceId,false);
            BookAudit audit=new BookAudit(lib,c).scan();
            assertEquals(1,audit.corrections.size());
            Library.Catalog fixed=audit.corrected();
            assertEquals(c.ids,fixed.ids);
            assertEquals("第十节：风",fixed.name(1));
            assertEquals("第九节：山",BookAudit.original(fixed,1));
            Book opened=Book.open(new File(lib.root,c.ids.get(1)));
            BookAudit.hideEmbeddedTitle(opened,BookAudit.original(fixed,1),fixed.name(1));
            assertEquals(fixed.name(1),opened.toc.get(0));
            if(opened.rows.get(1).len>80)assertFalse(opened.read(1).contains("第十节：风"));
            opened.close();
            assertEquals(1,new BookAudit(lib,fixed).scan().opened);
        }finally{lib.close();}
    }
    @Test public void reopensRealFilesAndInvalidatesProof()throws Exception{
        Library lib=new Library(RuntimeEnvironment.getApplication());
        try{
            Library.Catalog c=DownloadQueueTest.catalog(2);
            lib.saveChapter(c,0,null,"用于离线核对的测试文本".repeat(40),c.sourceId,false);
            File dir=new File(lib.root,c.ids.get(0));
            String stamp=BookAudit.stamp(c.name(0),BookAudit.local(dir,c.name(0)));
            BookAudit.record(dir,stamp,"ok:example.org");
            assertEquals("",BookAudit.evidence(dir,stamp+"x"));
            BookAudit a=new BookAudit(lib,c).scan();
            assertEquals(1,a.opened);
            assertEquals(1,a.verified);
            assertEquals(1,a.missing.size());
            assertThrows(java.io.IOException.class,()->BookAudit.local(dir,"错误的标题"));
        }finally{lib.close();}
    }
    @Test public void reversalsKeepOriginalUrls()throws Exception{
        JSONArray input=new JSONArray();
        for(int i:new int[]{206,2,1,3,4})input.put(new JSONObject().put("name","第"+i+"节").put("url","https://example.org/"+i));
        TocAudit t=TocAudit.analyze(input);
        assertEquals(2,t.moved);
        assertEquals(input.getJSONObject(2).getString("url"),t.rows.getJSONObject(1).getString("url"));
        assertEquals(0,TocAudit.analyze(t.rows).moved);
    }
    @Test public void rejectsWrongPage(){
        assertThrows(Source.Invalid.class,()->Source.checkHeading("第十章",org.jsoup.Jsoup.parse("<h1>第九章</h1>")));
    }
}
