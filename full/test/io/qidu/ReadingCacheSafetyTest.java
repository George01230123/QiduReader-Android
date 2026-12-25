// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import static org.junit.Assert.*;
import android.content.Context;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;

/** Synthetic local content; never treats fixtures as live website verification. */
@RunWith(RobolectricTestRunner.class)
public class ReadingCacheSafetyTest {
    Library library;
    Context context;
    @Before public void open() {
        context=RuntimeEnvironment.getApplication();
        context.deleteDatabase("source_registry.db");
        context.getSharedPreferences("sources",0).edit().clear().commit();
        Library.delete(new File(context.getFilesDir(),"online"));
        library=new Library(context);
    }
    @After public void close(){library.close();}
    Library.Catalog catalog()throws Exception {
        return new Library.Catalog("离线测试书","https://sample.qidu.invalid/book",
            new JSONArray().put(new JSONObject().put("name","第一章 雨停").put("url","https://sample.qidu.invalid/0")),"removed-source");
    }
    @Test public void ordinaryOnlineReadingCannotCacheAnAccessError()throws Exception {
        Library.Catalog c=catalog();
        assertThrows(Source.Invalid.class,()->library.saveChapter(c,0,null,"请输入验证码后继续阅读，这不是章节正文。",c.sourceId,false));
        assertFalse(library.cached(c.ids.get(0)));
    }
    @Test public void ordinaryOnlineReadingCannotCacheEmptyOrGarbledContent()throws Exception {
        Library.Catalog c=catalog();
        for(String invalid:new String[]{"   ","页面错误\ufffd\ufffd\ufffd正在加载，请等待内容显示。"})
            assertThrows(Source.Invalid.class,()->library.saveChapter(c,0,null,invalid,c.sourceId,false));
        assertFalse(library.cached(c.ids.get(0)));
    }
    @Test public void existingValidCacheRemainsReadableWithoutItsSource()throws Exception {
        Library.Catalog c=catalog();String body="雨停以后，街边的树叶仍然滴着水，远处的灯塔亮了起来。";
        library.saveChapter(c,0,null,body,c.sourceId,false);
        assertEquals(c.ids.get(0),library.prepare(c,0));
        Book book=Book.open(new File(library.root,c.ids.get(0)));
        try {StringBuilder text=new StringBuilder();for(int i=0;i<book.rows.size();i++)text.append(book.read(i));assertTrue(text.toString().contains(body));}
        finally {book.close();}
    }
    @Test public void catalogMetadataSurvivesLoadingAndSaving()throws Exception {
        Library.Catalog c=catalog();library.store(c);
        File file=new File(library.root,c.id+".json");
        JSONObject data=new JSONObject(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
        data.put("intro","海边的小镇迎来一位迟到的旅客。").put("latestChapter","第二章 灯塔");
        Files.write(file.toPath(),data.toString().getBytes(StandardCharsets.UTF_8));
        library.close();library=new Library(context);
        library.store(library.load(c.id));
        JSONObject saved=new JSONObject(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
        assertEquals("海边的小镇迎来一位迟到的旅客。",saved.optString("intro"));
        assertEquals("第二章 灯塔",saved.optString("latestChapter"));
    }
    @Test public void legacyCatalogMigrationRetainsBookMetadata()throws Exception {
        Source source=new Source(new JSONObject(Demo.json));library.saveSource(source,true);
        Library.Catalog old=new Library.Catalog("雨停以后","https://sample.qidu.invalid/book",catalog().rows)
            .metadata("https://sample.qidu.invalid/cover.jpg","作者甲").extendedMetadata("原简介","第三章 潮汐").report("原目录检测记录");
        library.store(old);
        Library.Catalog migrated=library.findCatalog(old.url,source.id);
        assertNotNull(migrated);assertEquals(source.id,migrated.sourceId);assertEquals(old.id,migrated.id);
        assertEquals(old.cover,migrated.cover);assertEquals(old.author,migrated.author);assertEquals(old.inspection,migrated.inspection);
        assertEquals(old.intro,migrated.intro);assertEquals(old.latestChapter,migrated.latestChapter);
    }
}
