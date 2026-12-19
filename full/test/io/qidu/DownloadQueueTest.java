package io.qidu;

import static org.junit.Assert.*;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
public class DownloadQueueTest {
    Context context;
    Library library;
    DownloadQueue queue;

    @Before public void setup() {
        context=RuntimeEnvironment.getApplication();
        context.deleteDatabase("source_registry.db");
        context.getSharedPreferences("sources",Context.MODE_PRIVATE).edit().clear().commit();
        library=new Library(context);
    }

    @After public void cleanup() {
        if(queue!=null)queue.close();
        if(library!=null)library.close();
    }

    @Test public void queueProcessesPersistedChapterTasks() throws Exception {
        Library.Catalog catalog=catalog(2);
        library.enqueueDownloads(catalog,List.of(0,1));
        queue=new DownloadQueue(library,()->{},DownloadQueueTest::writeCachedChapter);

        queue.resume();

        assertTrue(await(()->allInState(Library.DOWNLOAD_COMPLETED)));
        assertEquals(2,library.downloadTasks().size());
        assertTrue(library.downloadTasks().stream().allMatch(task->task.attempts==1));
    }

    @Test public void pauseFinishesTheCurrentChapterThenLeavesRemainingTasksPaused() throws Exception {
        Library.Catalog catalog=catalog(2);
        library.enqueueDownloads(catalog,List.of(0,1));
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        queue=new DownloadQueue(library,()->{},(store,task)->{
            entered.countDown();
            if(!release.await(2,TimeUnit.SECONDS))throw new IOException("test timeout");
            writeCachedChapter(store,task);
        });

        queue.resume();
        assertTrue(entered.await(2,TimeUnit.SECONDS));
        queue.pause();
        release.countDown();

        assertTrue(await(()->queue.isIdle()));
        List<Library.DownloadTask> tasks=library.downloadTasks();
        assertEquals(2,tasks.size());
        assertEquals(1,tasks.stream().filter(task->Library.DOWNLOAD_COMPLETED.equals(task.state)).count());
        assertEquals(1,tasks.stream().filter(task->Library.DOWNLOAD_PAUSED.equals(task.state)).count());
    }

    @Test public void failedChapterCanBeRetriedFromTheQueue() throws Exception {
        Library.Catalog catalog=catalog(1);
        library.enqueueDownloads(catalog,List.of(0));
        AtomicInteger attempts=new AtomicInteger();
        queue=new DownloadQueue(library,()->{},(store,task)->{
            if(attempts.getAndIncrement()==0)throw new IOException("offline");
            writeCachedChapter(store,task);
        });

        queue.resume();
        assertTrue(await(()->allInState(Library.DOWNLOAD_FAILED)));
        queue.retryFailed();

        assertTrue(await(()->allInState(Library.DOWNLOAD_COMPLETED)));
        assertEquals(2,attempts.get());
        assertEquals(2,library.downloadTasks().get(0).attempts);
    }

    boolean allInState(String state){
        List<Library.DownloadTask> tasks=library.downloadTasks();
        return !tasks.isEmpty()&&tasks.stream().allMatch(task->state.equals(task.state));
    }
    static boolean await(java.util.function.BooleanSupplier condition)throws InterruptedException{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
        while(System.nanoTime()<deadline){if(condition.getAsBoolean())return true;Thread.sleep(10);}
        return condition.getAsBoolean();
    }
    static void writeCachedChapter(Library library,Library.DownloadTask task)throws Exception{
        File dir=new File(library.root,task.id);
        if(!dir.mkdirs()&&!dir.isDirectory())throw new IOException("cache directory unavailable");
        if(!new File(dir,"index").createNewFile()&&!new File(dir,"index").isFile())throw new IOException("cache index unavailable");
    }
    static Library.Catalog catalog(int count)throws Exception{
        JSONArray rows=new JSONArray();
        for(int i=0;i<count;i++)rows.put(new JSONObject().put("name","章节"+i).put("url","https://sample.qidu.invalid/chapter/"+i));
        return new Library.Catalog("队列测试书","https://sample.qidu.invalid/book",rows,Library.sourceId("sample.qidu.invalid","队列测试源"));
    }
}
