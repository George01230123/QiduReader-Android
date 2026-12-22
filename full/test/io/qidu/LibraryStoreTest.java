package io.qidu;

import static org.junit.Assert.*;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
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

    @Test public void sourceRequestStatisticsAccumulateOutcomesAndLatency() throws Exception {
        Source source = new Source(new JSONObject(Demo.json));
        Library library = openLibrary();
        library.saveSource(source, true);

        library.recordSourceRequest(source.id, 120L, true);
        library.recordSourceRequest(source.id, 30L, false);
        library.recordSourceRequest(source.id, 90L, true);
        Library.SourceStats stats = library.sourceStats(source.id);

        assertNotNull(stats);
        assertEquals(3L, stats.requests);
        assertEquals(2L, stats.successes);
        assertEquals(1L, stats.failures);
        assertEquals(80L, stats.averageLatencyMs);
        assertEquals(90L, stats.lastLatencyMs);
        assertTrue(stats.lastSuccess);
        assertEquals("累计网页请求 3 次 · 获取成功率 67% · 平均耗时 80 ms · 最近 90 ms", stats.summary());

        Library reopened = openLibrary();
        Library.SourceStats persisted = reopened.sourceStats(source.id);
        assertNotNull(persisted);
        assertEquals(3L, persisted.requests);

        library.removeSource(source.id);
        assertNull(reopened.sourceStats(source.id));
    }

    @Test public void failedPageRequestIsRecordedAndOfflineDemoDoesNotPolluteStatistics() throws Exception {
        JSONObject unavailableJson = new JSONObject(Demo.json)
            .put("bookSourceName", "统计失败测试")
            .put("bookSourceUrl", "https://stats-test.invalid/")
            .put("searchUrl", "https://stats-test.invalid/search?q={{key}}");
        Source unavailable = new Source(unavailableJson);
        Library library = openLibrary();
        library.saveSource(unavailable, true);

        Source tracked = library.source(unavailable.id);
        assertThrows(Source.Invalid.class, () -> tracked.page(tracked.query("sample")));
        Library.SourceStats failed = library.sourceStats(unavailable.id);
        assertEquals(1L, failed.requests);
        assertEquals(1L, failed.failures);
        assertFalse(failed.lastSuccess);

        Source demo = new Source(new JSONObject(Demo.json));
        library.saveSource(demo, true);
        library.source(demo.id).rows(library.source(demo.id).query("雨停"), false);
        assertNull(library.sourceStats(demo.id));
    }

    @Test public void sourceStatisticsResetWhenTheRulesChangeAndRemainForAnIdenticalImport() throws Exception {
        Source source = new Source(new JSONObject(Demo.json));
        Library library = openLibrary();
        library.saveSource(source, true);
        library.recordSourceRequest(source.id, 25L, true);

        library.saveSource(new Source(new JSONObject(source.raw)), true);
        assertEquals(1L, library.sourceStats(source.id).requests);

        Source changed = new Source(new JSONObject(source.raw).put("searchUrl", "https://sample.qidu.invalid/search?q={{key}}&v=2"));
        assertEquals(source.id, changed.id);
        library.saveSource(changed, true);
        assertNull(library.sourceStats(source.id));
    }

    @Test public void cancelledRequestDoesNotLowerTheSourceSuccessRate() throws Exception {
        JSONObject json = new JSONObject(Demo.json)
            .put("bookSourceName", "取消统计测试")
            .put("bookSourceUrl", "https://stats-cancel.example/")
            .put("searchUrl", "https://stats-cancel.example/search?q={{key}}");
        Source source = new Source(json);
        Library library = openLibrary();
        library.saveSource(source, true);
        Source tracked = library.source(source.id);
        boolean wasInterrupted = Thread.interrupted();
        try {
            Thread.currentThread().interrupt();
            tracked.observeRequest(System.nanoTime(), false);
            assertNull(library.sourceStats(source.id));
        } finally {
            Thread.interrupted();
            if (wasInterrupted) Thread.currentThread().interrupt();
        }
    }

    @Test public void successfulRequestObserverRecordsALatencySample() throws Exception {
        JSONObject json = new JSONObject(Demo.json)
            .put("bookSourceName", "统计成功测试")
            .put("bookSourceUrl", "https://stats-success.example/")
            .put("searchUrl", "https://stats-success.example/search?q={{key}}");
        Source source = new Source(json);
        Library library = openLibrary();
        library.saveSource(source, true);

        Source tracked = library.source(source.id);
        tracked.observeRequest(System.nanoTime() - 25_000_000L, true);

        Library.SourceStats stats = library.sourceStats(source.id);
        assertEquals(1L, stats.requests);
        assertEquals(1L, stats.successes);
        assertEquals(0L, stats.failures);
        assertTrue(stats.lastSuccess);
        assertTrue(stats.lastLatencyMs >= 25L);
    }

    @Test public void versionTwoDatabaseUpgradeAddsDownloadTaskStorageWithoutDroppingSources() throws Exception {
        Source source = new Source(new JSONObject(Demo.json));
        SQLiteDatabase old = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath("source_registry.db"), null);
        old.execSQL("CREATE TABLE sources (id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, host TEXT NOT NULL, group_name TEXT NOT NULL, raw TEXT NOT NULL, enabled INTEGER NOT NULL, updated INTEGER NOT NULL)");
        old.execSQL("CREATE INDEX sources_host ON sources(host)");
        old.execSQL("CREATE INDEX sources_name ON sources(name)");
        old.execSQL("CREATE TABLE migration_meta (name TEXT PRIMARY KEY NOT NULL, value INTEGER NOT NULL)");
        old.execSQL("CREATE TABLE source_stats (source_id TEXT PRIMARY KEY NOT NULL, requests INTEGER NOT NULL, successes INTEGER NOT NULL, failures INTEGER NOT NULL, total_latency_ms INTEGER NOT NULL, last_latency_ms INTEGER NOT NULL, last_success INTEGER NOT NULL, updated INTEGER NOT NULL)");
        ContentValues row = new ContentValues();
        row.put("id", source.id); row.put("name", source.name); row.put("host", source.host);
        row.put("group_name", source.group); row.put("raw", source.raw); row.put("enabled", 1); row.put("updated", 1L);
        old.insertOrThrow("sources", null, row);
        old.setVersion(2);
        old.close();

        Library upgraded = openLibrary();
        assertNotNull(upgraded.sourceEntry(source.id));
        try (Cursor tables = upgraded.sourceDb.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='chapter_downloads'", null)) {
            assertTrue("version 3 chapter download table was not created", tables.moveToFirst());
        }
    }

    @Test public void chapterQueueSkipsCachedChaptersAndDeduplicatesRepeatedRequests() throws Exception {
        Library library = openLibrary();
        Library.Catalog catalog = testCatalog(3);
        File cached = new File(library.root, catalog.ids.get(2));
        assertTrue(cached.mkdirs());
        assertTrue(new File(cached, "index").createNewFile());

        assertEquals(2, library.enqueueDownloads(catalog, List.of(0, 1, 1, 2)));
        assertEquals(0, library.enqueueDownloads(catalog, List.of(0, 1, 2)));
        List<Library.DownloadTask> tasks = library.downloadTasks();
        assertEquals(2, tasks.size());
        assertEquals(Library.DOWNLOAD_QUEUED, tasks.get(0).state);
        assertEquals(Library.DOWNLOAD_QUEUED, tasks.get(1).state);
        assertEquals(catalog.id, tasks.get(0).catalogId);
    }

    @Test public void chapterQueuePersistsPauseRetryRecoveryAndCompletionStates() throws Exception {
        Library library = openLibrary();
        Library.Catalog catalog = testCatalog(2);
        assertEquals(2, library.enqueueDownloads(catalog, List.of(0, 1)));

        Library.DownloadTask active = library.nextDownloadTask();
        assertEquals(Library.DOWNLOAD_RUNNING, active.state);
        assertEquals(1, active.attempts);
        library.pauseQueuedDownloads();
        library.failDownload(active.id, "连接超时");
        library.retryFailedDownloads();

        Library.DownloadTask retry = library.nextDownloadTask();
        assertEquals(active.id, retry.id);
        assertEquals(2, retry.attempts);
        library.completeDownload(retry.id);
        library.resumePausedDownloads();
        Library.DownloadTask interrupted = library.nextDownloadTask();
        assertNotNull(interrupted);
        library.recoverDownloadTasks();

        List<Library.DownloadTask> tasks = library.downloadTasks();
        assertEquals(2, tasks.size());
        Library.DownloadTask completed = tasks.get(0).id.equals(retry.id)?tasks.get(0):tasks.get(1);
        Library.DownloadTask paused = tasks.get(0).id.equals(interrupted.id)?tasks.get(0):tasks.get(1);
        assertEquals(Library.DOWNLOAD_COMPLETED, completed.state);
        assertEquals(Library.DOWNLOAD_QUEUED, paused.state);
        assertTrue(paused.error.contains("中断"));
        library.clearCompletedDownloads();
        assertEquals(1, library.downloadTasks().size());
    }

    @Test public void removingAnOnlineBookAlsoRemovesItsQueuedChapterTasks() throws Exception {
        Library library = openLibrary();
        library.saveSource(new Source(new JSONObject(Demo.json).put("bookSourceName", "队列测试源")), true);
        Library.Catalog catalog = testCatalog(2);
        assertEquals(2, library.enqueueDownloads(catalog, List.of(0, 1)));

        library.remove(catalog.id, context.getSharedPreferences("reader", Context.MODE_PRIVATE));

        assertTrue(library.downloadTasks().isEmpty());
        library.nextDownloadTask();
        assertThrows(java.io.InterruptedIOException.class, () -> library.prepareForDownload(catalog, 0, catalog.ids.get(0)));
        assertFalse(library.cached(catalog.ids.get(0)));
    }

    static Library.Catalog testCatalog(int count) throws Exception {
        org.json.JSONArray rows = new org.json.JSONArray();
        for (int i = 0; i < count; i++) rows.put(new JSONObject().put("name", "章节" + i).put("url", "https://sample.qidu.invalid/" + i));
        return new Library.Catalog("队列测试书", "https://sample.qidu.invalid/book", rows, Library.sourceId("sample.qidu.invalid", "队列测试源"));
    }

    @Test public void failedRepositoryUpdatePreservesSourcesProgressCacheAndTasks()throws Exception{
        Library library=openLibrary();Source source=new Source(new JSONObject(Demo.json));library.saveSource(source,true);
        Library.Catalog catalog=testCatalog(2);library.storeComplete(catalog);library.enqueueDownloads(catalog,List.of(1));
        File cached=new File(library.root,catalog.ids.get(0));assertTrue(cached.mkdirs());assertTrue(new File(cached,"index").createNewFile());
        library.db.edit().putString("last:"+catalog.id,catalog.ids.get(0)).commit();
        String original=library.sourceRaw(source.id);
        Repository repo=new Repository(h->List.of(java.net.InetAddress.getByName("198.18.0.10")));
        assertThrows(Repository.Failure.class,()->repo.load("https://example.org/source.json"));
        assertEquals(original,library.sourceRaw(source.id));assertTrue(library.sourceEntry(source.id).enabled);
        assertEquals(catalog.ids.get(0),library.str("last:"+catalog.id));assertEquals(1,library.downloadTasks().size());
        library.removeSource(source.id);
        assertEquals(catalog.ids.get(0),library.prepare(catalog,0));assertTrue(library.cached(catalog.ids.get(0)));
        assertEquals(1,library.downloadTasks().size());
    }
    @Test public void ignoredSqliteWriteCannotCommitPartialSourceUpdate()throws Exception{
        Library library=openLibrary();Source original=new Source(new JSONObject(Demo.json));library.saveSource(original,true);
        library.sourceDb.execSQL("CREATE TRIGGER reject_source BEFORE INSERT ON sources BEGIN SELECT RAISE(IGNORE); END");
        Source changed=new Source(new JSONObject(Demo.json).put("bookSourceGroup","new"));
        assertThrows(Source.Invalid.class,()->library.saveSource(changed,true));
        assertEquals(original.raw,library.sourceRaw(original.id));
    }

    @Test public void versionOneDatabaseUpgradePreservesSourcesAndCreatesStatisticsTable() throws Exception {
        Source source = new Source(new JSONObject(Demo.json));
        SQLiteDatabase old = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath("source_registry.db"), null);
        old.execSQL("CREATE TABLE sources (id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, host TEXT NOT NULL, group_name TEXT NOT NULL, raw TEXT NOT NULL, enabled INTEGER NOT NULL, updated INTEGER NOT NULL)");
        old.execSQL("CREATE INDEX sources_host ON sources(host)");
        old.execSQL("CREATE INDEX sources_name ON sources(name)");
        old.execSQL("CREATE TABLE migration_meta (name TEXT PRIMARY KEY NOT NULL, value INTEGER NOT NULL)");
        ContentValues row = new ContentValues();
        row.put("id", source.id); row.put("name", source.name); row.put("host", source.host);
        row.put("group_name", source.group); row.put("raw", source.raw); row.put("enabled", 1); row.put("updated", 1L);
        old.insertOrThrow("sources", null, row);
        old.setVersion(1);
        old.close();

        Library upgraded = openLibrary();
        assertEquals(source.id, upgraded.sourceEntry(source.id).id);
        try (Cursor tables = upgraded.sourceDb.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='source_stats'", null)) {
            assertTrue("version 2 source statistics table was not created", tables.moveToFirst());
        }
    }

}
