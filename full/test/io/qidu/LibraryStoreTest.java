package io.qidu;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
public class LibraryStoreTest {
    Context context;
    final ArrayList<Library> opened = new ArrayList<>();

    Library openLibrary(){Library library=new Library(context);opened.add(library);return library;}

    @After public void closeDatabases(){for(Library library:opened)library.close();}

    @Before public void resetStore() {
        context = RuntimeEnvironment.getApplication();
        context.deleteDatabase("source_registry.db");
        context.getSharedPreferences("sources", Context.MODE_PRIVATE).edit().clear().commit();
    }

    @Test public void legacyHostKeyedSourcesMigrateWithEnabledStateAndDistinctSameHostRules() throws Exception {
        Source first = new Source(new JSONObject(Demo.json));
        JSONObject secondJson = new JSONObject(Demo.json).put("bookSourceName", "雨停测试站");
        Source second = new Source(secondJson);
        SharedPreferences legacy = context.getSharedPreferences("sources", Context.MODE_PRIVATE);
        legacy.edit()
            .putString("src:" + first.host, first.raw)
            .putString("label:" + first.host, first.name)
            .putBoolean("enabled:" + first.host, false)
            .commit();

        Library library = openLibrary();
        List<Library.SourceEntry> entries = library.sources();

        assertEquals(1, entries.size());
        assertEquals(first.id, entries.get(0).id);
        assertEquals(first.name, entries.get(0).name);
        assertFalse(entries.get(0).enabled);
        assertNull(legacy.getString("src:" + first.host, null));

        library.saveSource(second, true);
        entries = library.sources();
        assertEquals(2, entries.size());
        assertNotEquals(entries.get(0).id, entries.get(1).id);
    }

    @Test public void sourceRecordsCanBeDisabledAndRemovedIndependently() throws Exception {
        Source first = new Source(new JSONObject(Demo.json));
        Source second = new Source(new JSONObject(Demo.json).put("bookSourceName", "另一个名字"));
        Library library = openLibrary();

        library.saveSource(first, true);
        library.saveSource(second, true);
        library.setSourceEnabled(first.id, false);

        assertFalse(library.sourceEntry(first.id).enabled);
        assertTrue(library.sourceEntry(second.id).enabled);
        library.removeSource(first.id);
        assertNull(library.sourceEntry(first.id));
        assertNotNull(library.sourceEntry(second.id));
    }

    @Test public void staleLegacyPreferencesCannotOverwriteANewerDatabaseSource() throws Exception {
        Source original = new Source(new JSONObject(Demo.json));
        SharedPreferences legacy = context.getSharedPreferences("sources", Context.MODE_PRIVATE);
        legacy.edit().putString("src:" + original.host, original.raw).commit();
        Library firstOpen = openLibrary();

        JSONObject newerJson = new JSONObject(Demo.json).put("bookSourceGroup", "已更新");
        Source newer = new Source(newerJson);
        firstOpen.saveSource(newer, true);
        legacy.edit().putString("src:" + original.host, original.raw).commit();
        Library reopened = openLibrary();

        assertTrue(reopened.sourceRaw(newer.id).contains("已更新"));
        assertEquals("已更新", reopened.sourceEntry(newer.id).group);
    }

    @Test public void legacyCatalogRefreshDoesNotGuessBetweenSameHostSources() throws Exception {
        Library library = openLibrary();
        library.saveSource(new Source(new JSONObject(Demo.json)), true);
        library.saveSource(new Source(new JSONObject(Demo.json).put("bookSourceName", "另一个解析规则")), true);
        Library.Catalog old = new Library.Catalog("旧书", "https://sample.qidu.invalid/book", new org.json.JSONArray());

        assertThrows(Source.Invalid.class, () -> library.sourceForCatalog(old));
    }

    @Test public void existingBookUrlReusesItsCacheIdentityForTheSameSource() throws Exception {
        Library library = openLibrary();
        Source source = new Source(new JSONObject(Demo.json));
        library.saveSource(source, true);
        String url = "https://sample.qidu.invalid/book";
        String oldId = Library.key(url);
        Library.Catalog legacy = new Library.Catalog("旧书", url, new org.json.JSONArray());
        library.store(legacy);

        Library.Catalog recovered = library.findCatalog(url, source.id);

        assertEquals(oldId, recovered.id);
        assertEquals(source.id, recovered.sourceId);
        assertEquals("旧书", library.load(oldId).title);
    }

    @Test public void sameBookUrlFromTwoDifferentSourcesGetsSeparateCacheIdentity() throws Exception {
        Library library = openLibrary();
        Source first = new Source(new JSONObject(Demo.json));
        Source second = new Source(new JSONObject(Demo.json).put("bookSourceName", "第二套规则"));
        library.saveSource(first, true);library.saveSource(second, true);
        String url = "https://sample.qidu.invalid/book";

        Library.Catalog firstBook = new Library.Catalog("旧书", url, new org.json.JSONArray(), first.id);
        Library.Catalog secondBook = new Library.Catalog("旧书", url, new org.json.JSONArray(), second.id);

        assertNotEquals(firstBook.id, secondBook.id);
        assertNull(library.findCatalog(url, second.id));
    }

    @Test public void sourceBackupCanBeImportedAsAJsonArrayAndHonorsSizeLimit() throws Exception {
        Library library = openLibrary();
        library.saveSource(new Source(new JSONObject(Demo.json)), true);
        library.saveSource(new Source(new JSONObject(Demo.json).put("bookSourceName", "同域第二份规则")), false);

        String backup = library.exportSources(1024 * 1024);
        assertEquals(2, new org.json.JSONArray(backup).length());
        assertThrows(Source.Invalid.class, () -> library.exportSources(1));
    }

    @Test public void thousandSourcesCanBeSavedListedAndLookedUp() throws Exception {
        Library library = openLibrary();
        ArrayList<Source> batch = new ArrayList<>();
        for (int i = 0; i < 1000; i++)
            batch.add(new Source(new JSONObject(Demo.json).put("bookSourceName", "规模测试-" + i)));

        library.saveSources(batch, true);

        assertEquals(1000, library.sourceCount());
        assertEquals(1000, library.sources().size());
        assertEquals("规模测试-731", library.sourceEntry(Library.sourceId(Source.DEMO, "规模测试-731")).name);
    }
}
