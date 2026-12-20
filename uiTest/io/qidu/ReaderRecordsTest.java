// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.text.SpannableString;
import android.text.style.BackgroundColorSpan;
import java.io.File;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
public class ReaderRecordsTest {
    ActivityController<Main> controller;
    Main m;

    @Before public void setup(){
        controller=Robolectric.buildActivity(Main.class).setup();
        m=controller.get();m.id="sample";
    }
    @After public void stop(){controller.pause().stop().destroy();}
    ReaderRecords open(String source)throws Exception{
        if(m.book!=null)m.book.close();
        File dir=Files.createTempDirectory("records").toFile();
        Files.write(new File(dir,"raw").toPath(),source.getBytes(StandardCharsets.UTF_8));
        Book.build(dir,"sample.txt","UTF-8");
        m.book=Book.open(dir);
        return new ReaderRecords(m);
    }
    @Test public void migrateOnceWithoutInventingDate()throws Exception{
        String old="[{\"id\":\"sample\",\"pos\":2,\"quote\":\"旧版\",\"geometry\":\"a\"}]";
        m.prefs.edit().putString("samplebookmarks",old).apply();
        ReaderRecords store=open("这里旧版书签");
        JSONObject item=store.items.get(0);
        assertEquals("bookmark",item.getString("kind"));assertEquals(0,item.getLong("created"));
        assertEquals("a",item.getString("geometry"));
        assertEquals(2,store.resolve(item));
        store.remove(item);assertTrue(new ReaderRecords(m).items.isEmpty());
        assertEquals(old,m.prefs.getString("samplebookmarks",""));
    }
    @Test public void preserveQuoteAcrossMultipleRows()throws Exception{
        ReaderRecords store=open("一".repeat(5000)+"二".repeat(5000));
        int split=m.book.rows.get(1).start;
        JSONObject item=store.create("highlight",split-3,split+8).put("color",0x66443322);
        store.save(item);
        store=new ReaderRecords(m);
        for(int i=0;i<2;i++){
            SpannableString text=new SpannableString(m.book.read(i));
            store.paint(text,i);
            BackgroundColorSpan[] spans=text.getSpans(0,text.length(),BackgroundColorSpan.class);
            assertEquals(1,spans.length);assertEquals(0x66443322,spans[0].getBackgroundColor());
            assertEquals(i==0?3:8,text.getSpanEnd(spans[0])-text.getSpanStart(spans[0]));
        }
        store.remove(item);assertFalse(store.hasHighlights(0));assertFalse(store.hasHighlights(1));
    }
    @Test public void changedChapterUsesContextNotFirstOccurrence()throws Exception{
        String source="第一章 初遇\n甲乙河边再见。";
        ReaderRecords store=open(source);
        int start=source.indexOf("河边");
        JSONObject mark=store.create("highlight",start,start+2);
        store.save(mark);
        String edited="第一章 初遇\n甲甲河边无关。甲乙河边再见。";
        store=open(edited);
        assertEquals(edited.lastIndexOf("河边"),store.resolve(mark));
        assertEquals(edited.lastIndexOf("河边")+2,mark.getInt("end"));
        store=open("第一章 初遇\n摘录已不存在。");
        assertEquals(-1,store.resolve(mark));assertFalse(store.hasHighlights(1));
    }
    @Test public void recoverAfterLongEarlierInsertion()throws Exception{
        String source="第二章 目标\n山川湖海。";
        ReaderRecords store=open(source);
        JSONObject mark=store.create("bookmark",source.indexOf("湖海"),source.indexOf("湖海")).put("geometry","old");
        String other="第一章 说明\n"+"甲".repeat(50000)+"\n"+source;
        store=open(other);
        assertEquals(other.indexOf("湖海"),store.resolve(mark));assertFalse(mark.has("geometry"));
    }
    @Test public void noHighlightLeaksIntoUnrelatedChapter()throws Exception{
        String original="第一章 开始\n风声。\n第二章 续篇\n风声。";
        ReaderRecords store=open(original);
        int start=original.indexOf("风声");
        JSONObject mark=store.create("highlight",start,start+2);
        store.save(mark);
        store=open(original.replaceFirst("风声","雨声"));
        assertEquals(-1,store.resolve(mark));
        assertFalse(store.hasHighlights(3));
    }
    @Test public void notesAndHistoryStayInBook()throws Exception{
        ReaderRecords store=open("长路".repeat(100));
        JSONObject note=store.create("note",2,4).put("body","清晨").put("tags","出行");
        store.save(note);note.put("body","午后");store.save(note);
        for(int i=0;i<55;i++)store.save(store.create("history",i,i));
        store.save(store.create("history",54,54));
        m.id="other";assertTrue(new ReaderRecords(m).items.isEmpty());
        m.id="sample";store=new ReaderRecords(m);
        assertEquals(51,store.items.size());assertEquals(54,store.items.get(0).getInt("pos"));
        assertEquals("午后",store.items.get(50).getString("body"));
        assertEquals("出行",store.items.get(50).getString("tags"));
    }
}
