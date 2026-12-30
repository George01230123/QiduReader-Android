// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.content.Context;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class SourceFallbackTest {
    Library lib; Source first,second;
    @Before public void setup()throws Exception{
        Context context=RuntimeEnvironment.getApplication();
        context.deleteDatabase("source_registry.db");
        context.getSharedPreferences("sources",0).edit().clear().commit();
        lib=new Library(context);
        first=new Source(new JSONObject(Demo.json).put("bookSourceName","甲"));
        second=new Source(new JSONObject(Demo.json).put("bookSourceName","乙"));
        lib.saveSource(first,true);lib.saveSource(second,false);
    }
    @After public void close(){lib.close();}
    @Test public void allOtherSourcesOffAndTimestampsPreserved()throws Exception{
        long original=lib.sourceEntry(first.id).updated;
        PassedSources.apply(lib,new JSONObject().put(second.id,Library.key(lib.sourceRaw(second.id))));
        assertFalse(lib.sourceEntry(first.id).enabled);
        assertTrue(lib.sourceEntry(second.id).enabled);
        assertEquals(original,lib.sourceEntry(first.id).updated);
    }
    @Test public void staleAndEmptyResultsLeaveAllStatesUntouched()throws Exception{
        assertThrows(Source.Invalid.class,()->PassedSources.apply(lib,new JSONObject()));
        JSONObject stale=new JSONObject().put(second.id,Library.key(lib.sourceRaw(second.id))).put(first.id,"wrong");
        assertThrows(Source.Invalid.class,()->PassedSources.apply(lib,stale));
        assertTrue(lib.sourceEntry(first.id).enabled);
        assertFalse(lib.sourceEntry(second.id).enabled);
    }
    @Test public void oldReportsMustBeCompleteAndUnambiguous()throws Exception{
        String report="检测完成 · 日期\n已检 2 / 2 · 可用 1 条 · 1 个域名\n\n通过\n乙 · "+second.host+" · 可用 12 章 · 第一章 初见 · 310 字符\n\n未通过\n甲";
        assertTrue(PassedSources.legacy(report,lib.sources(),lib).has(second.id));
        assertNull(PassedSources.legacy(report.replace("2 / 2","1 / 2"),lib.sources(),lib));
        assertNull(PassedSources.legacy(report.replace("检测完成","已停止"),lib.sources(),lib));
        assertNull(PassedSources.legacy(report.replace("乙 ·","丙 ·"),lib.sources(),lib));
    }
    Library.Catalog book(String source,String... titles)throws Exception{
        JSONArray rows=new JSONArray();
        for(int i=0;i<titles.length;i++)rows.put(new JSONObject().put("name",titles[i]).put("url","https://"+source+".example/"+i));
        return new Library.Catalog("同名作品","https://"+source+".example/",rows,source).metadata("","作者");
    }
    @Test public void matchNeedsUniqueChapterAndIdentity()throws Exception{
        Library.Catalog a=book("a","第一章 初见","第二章 重逢");
        Library.Catalog b=book("b","序","第1节：初见","第二章 重逢");
        assertEquals(1,SourceFallback.match(a,0,b));
        assertEquals(-1,SourceFallback.match(a,0,b.metadata("","另一作者")));
        assertEquals(-1,SourceFallback.match(a,0,book("b","第1章 初见","第一章 初见")));
        assertEquals(-1,SourceFallback.match(a,0,book("b","第1章 其他")));
        assertEquals(-1,SourceFallback.match(a,0,book("b","第2章 初见")));
        assertEquals(-1,SourceFallback.match(a,0,book("b","第1章 初见").metadata("","")));
        assertEquals(0,SourceFallback.match(a,0,book("b","第1章 初见","第2节 重逢").metadata("","")));
    }
    @Test public void localCacheHasPriorityWithDisabledOriginal()throws Exception{
        Library.Catalog a=book("a","第一章 初见");
        lib.db.edit().putBoolean("autoSwitch",true).commit();
        lib.saveChapter(a,0,null,"独立测试正文，已有章节在主站停用时仍应优先使用离线缓存。",first.id,false);
        assertEquals(a.ids.get(0),lib.prepare(a,0));
        assertEquals(first.host,lib.cachedHost(a.ids.get(0)));
    }

    @Test public void disabledPrimaryFallsBackOnlyWithOptInAndPreservesOriginalKey()throws Exception{
        Library.Catalog book=book("primary","第一章 末班车","第二章 灯塔");
        book.title="雨停以后";book.author="栖读";
        String original=Demo.scenes[0];
        try{
            Demo.scenes[0]=String.join("。",Collections.nCopies(6,original));
            assertThrows(Source.Invalid.class,()->lib.prepare(book,0));
            lib.db.edit().putBoolean("autoSwitch",true).commit();
            assertEquals(book.ids.get(0),lib.prepare(book,0));
            assertEquals(first.host,lib.cachedHost(book.ids.get(0)));
            assertEquals("primary",book.sourceId);
            assertFalse(lib.cached(book.ids.get(1)));
        }finally{Demo.scenes[0]=original;}
    }
    @Test public void cancelledRequestNeverSwitchesOrWrites()throws Exception{
        lib.db.edit().putBoolean("autoSwitch",true).commit();
        Library.Catalog book=book("primary","第一章 末班车");
        Source.CallGroup group=new Source.CallGroup(true);
        Source.enterCallGroup(group);
        try{
            group.cancel();
            assertThrows(java.io.InterruptedIOException.class,()->lib.prepare(book,0));
            assertFalse(lib.cached(book.ids.get(0)));
        }finally{Source.leaveCallGroup(group);}
    }
}
