// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.content.Context;
import java.lang.reflect.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import static org.junit.Assert.*;

/** All rules here are original synthetic fixtures, not a live website verification. */
@RunWith(RobolectricTestRunner.class)
public class BuiltinSourcesTest {
    Context context;Library library;
    @Before public void open(){context=RuntimeEnvironment.getApplication();context.deleteDatabase("source_registry.db");
        context.getSharedPreferences("sources",0).edit().clear().commit();library=new Library(context);}
    @After public void close(){library.close();}
    JSONObject entry(String name,boolean verified)throws Exception{
        JSONObject source=new JSONObject(Demo.json).put("bookSourceName",name);
        source.put("category","综合小说");
        source.put("verification",new JSONObject().put("search",verified?"passed":"pending")
            .put("toc",verified?"passed":"pending").put("content",verified?"passed":"pending").put("checkedAt",1234));
        return source;
    }
    String manifest(JSONObject... entries)throws Exception{
        JSONArray sources=new JSONArray();for(JSONObject entry:entries)sources.put(entry);
        return new JSONObject().put("schemaVersion",1).put("version","fixture-1").put("sources",sources).toString();
    }
    int install(String manifest,boolean restore)throws Exception{
        // Reflection keeps the red test compilable before the new lifecycle API exists.
        try{return (Integer)Library.class.getDeclaredMethod("installBuiltins",String.class,boolean.class).invoke(library,manifest,restore);}
        catch(InvocationTargetException error){throw (Exception)error.getCause();}
    }
    @Test public void onlyFullyVerifiedEntriesAreInstalledAndDuplicateIdsAreIgnored()throws Exception{
        JSONObject good=entry("已验证夹具",true),pending=entry("待验证夹具",false),bad=entry("坏链接夹具",true).put("bookSourceUrl","http://example.org");
        assertEquals(1,install(manifest(good,good,pending,bad),false));assertEquals(1,library.sourceCount());
        assertTrue(library.sources().get(0).enabled);assertEquals("已验证夹具",library.sources().get(0).name);
    }
    @Test public void restartAndUpgradeKeepUserEditedRulesAndDisabledState()throws Exception{
        JSONObject original=entry("同一书源",true);Source user=new Source(new JSONObject(original.toString()).put("bookSourceGroup","用户自定义分类").put("searchUrl","/search?q={{key}}&custom=1"));
        library.saveSource(user,false);library.recordSourceRequest(user.id,25,true);
        library.db.edit().putString("test-reading-progress","chapter-42").commit();
        assertEquals(1,install(manifest(original,entry("新增内置源",true)),false));
        library.close();library=new Library(context);
        assertEquals(0,install(manifest(original,entry("新增内置源",true)),false));
        assertFalse(library.sourceEntry(user.id).enabled);assertEquals(user.raw,library.sourceRaw(user.id));
        assertEquals(1,library.sourceStats(user.id).requests);assertEquals("chapter-42",library.str("test-reading-progress"));
    }
    @Test public void removedBuiltinsStayRemovedUntilExplicitRestore()throws Exception{
        JSONObject raw=entry("可移除夹具",true);String manifest=manifest(raw);Source source=new Source(raw);
        assertEquals(1,install(manifest,false));library.removeSource(source.id);
        library.close();library=new Library(context);assertEquals(0,install(manifest,false));assertEquals(0,library.sourceCount());
        assertEquals(1,install(manifest,true));assertNotNull(library.sourceEntry(source.id));
        library.setSourceEnabled(source.id,false);assertEquals(0,install(manifest,true));assertFalse(library.sourceEntry(source.id).enabled);
    }
    @Test public void removingAnImportedRuleAlsoPreventsLaterBuiltinResurrection()throws Exception{
        JSONObject raw=entry("先导入再删除",true);Source source=new Source(raw);library.saveSource(source,true);library.removeSource(source.id);
        assertEquals(0,install(manifest(raw),false));assertEquals(0,library.sourceCount());
    }
    @Test public void failedInstallRollsBackAllSourceRowsAndRestoreTombstones()throws Exception{
        JSONObject first=entry("第一项",true),broken=entry("Broken",true);Source firstSource=new Source(first);
        library.removeSource(firstSource.id);
        library.sourceDb.execSQL("CREATE TRIGGER reject_builtin BEFORE INSERT ON sources WHEN NEW.name='Broken' BEGIN SELECT RAISE(FAIL,'fixture failure'); END");
        assertThrows(Source.Invalid.class,()->install(manifest(first,broken),true));assertEquals(0,library.sourceCount());
        library.sourceDb.execSQL("DROP TRIGGER reject_builtin");assertEquals(0,install(manifest(first),false));
    }
    @Test public void wrongManifestVersionDoesNotChangeExistingSources()throws Exception{
        Source existing=new Source(entry("原有书源",true));library.saveSource(existing,false);
        String invalid=new JSONObject(manifest(entry("新书源",true))).put("schemaVersion",99).toString();
        assertThrows(Source.Invalid.class,()->install(invalid,false));assertEquals(1,library.sourceCount());assertFalse(library.sourceEntry(existing.id).enabled);
    }
}
