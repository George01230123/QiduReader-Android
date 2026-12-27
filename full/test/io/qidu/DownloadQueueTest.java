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
    @Test public void queueKeepsTlsResetAndNetworkChangeExplanations(){
        javax.net.ssl.SSLHandshakeException reset=new javax.net.ssl.SSLHandshakeException("Connection reset");
        reset.initCause(new java.net.SocketException("Connection reset"));
        assertTrue(DownloadQueue.message(reset),DownloadQueue.message(reset).contains("Connection reset"));
        assertTrue(DownloadQueue.message(new NetworkRoute.Changed()).contains("网络已切换"));
    }
    @Test public void queueRetriesWrappedTransportResetButNeverCertificateFailure(){
        javax.net.ssl.SSLHandshakeException reset=new javax.net.ssl.SSLHandshakeException("Connection reset");
        reset.initCause(new java.net.SocketException("Connection reset"));assertTrue(DownloadQueue.transientError(reset));
        javax.net.ssl.SSLHandshakeException certificate=new javax.net.ssl.SSLHandshakeException("invalid certificate");
        certificate.initCause(new java.security.cert.CertificateException("untrusted"));assertFalse(DownloadQueue.transientError(certificate));
    }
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

        queue.setLimit(1);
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
            if(attempts.getAndIncrement()==0)throw new Source.Invalid("正文缺失");
            writeCachedChapter(store,task);
        });

        queue.resume();
        assertTrue(await(()->allInState(Library.DOWNLOAD_FAILED)));
        queue.retryFailed();

        assertTrue(await(()->allInState(Library.DOWNLOAD_COMPLETED)));
        assertEquals(2,attempts.get());
        assertEquals(2,library.downloadTasks().get(0).attempts);
    }

    @Test public void classifiedHttpRateLimitStillRetriesAndConnectionResetMessageIsSpecific(){
        assertTrue(DownloadQueue.transientError(new Source.Invalid(Source.httpError(429))));
        assertTrue(DownloadQueue.transientError(new Source.Invalid(Source.httpError(503))));
        assertTrue(DownloadQueue.message(new java.net.SocketException("Connection reset")).contains("Connection reset"));
    }

    @Test public void transientFailureRetriesWithoutManualInput() throws Exception {
        library.enqueueDownloads(catalog(1),List.of(0));
        AtomicInteger attempts=new AtomicInteger();
        queue=new DownloadQueue(library,()->{},(store,task)->{
            if(attempts.incrementAndGet()==1)throw new java.net.SocketTimeoutException();
            writeCachedChapter(store,task);
        });
        queue.start();
        assertTrue(await(()->allInState(Library.DOWNLOAD_COMPLETED)));
        assertEquals(2,attempts.get());
    }

    @Test public void networkLossRequeuesThenResumesWithoutTouchingPausedBooks() throws Exception {
        Library.Catalog first=catalog(2);
        Library.Catalog second=new Library.Catalog("第二本","https://sample.qidu.invalid/book2",first.rows,first.sourceId);
        library.enqueueDownloads(first,List.of(0,1));
        library.enqueueDownloads(second,List.of(0));
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        AtomicInteger attempts=new AtomicInteger();
        queue=new DownloadQueue(library,()->{},(store,task)->{
            if(attempts.incrementAndGet()==1){
                entered.countDown();
                release.await(2,TimeUnit.SECONDS);
                throw new IOException("network changed");
            }
            writeCachedChapter(store,task);
        });
        queue.setLimit(1);
        queue.pause(second.id);
        queue.start();
        assertTrue(entered.await(2,TimeUnit.SECONDS));
        queue.network(false);
        release.countDown();
        assertTrue(await(queue::isIdle));
        assertEquals(1,attempts.get());
        queue.network(true);
        assertTrue(await(()->queue.isIdle()&&attempts.get()==3));
        assertFalse(library.cached(second.ids.get(0)));
        queue.resume(second.id);
        assertTrue(await(()->allInState(Library.DOWNLOAD_COMPLETED)));
        assertEquals(4,attempts.get());
    }

    @Test public void cancelledAttemptCannotCompleteOrFailItsReplacement() throws Exception {
        Library.Catalog book=catalog(1);
        library.enqueueDownloads(book,List.of(0));
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        AtomicInteger attempts=new AtomicInteger();
        queue=new DownloadQueue(library,()->{},(store,task)->{
            if(attempts.incrementAndGet()==1){
                entered.countDown();
                release.await(2,TimeUnit.SECONDS);
                throw new Source.Invalid("旧请求");
            }
            writeCachedChapter(store,task);
        });
        queue.start();
        assertTrue(entered.await(2,TimeUnit.SECONDS));
        queue.cancel(false);
        assertTrue(library.downloadTasks().isEmpty());
        assertEquals(1,library.enqueueDownloads(book,List.of(0)));
        queue.start();release.countDown();
        assertTrue(await(()->allInState(Library.DOWNLOAD_COMPLETED)));
        assertEquals(2,attempts.get());
        queue.cancel(false);
        assertEquals(1,library.downloadTasks().size());
        queue.cancel(true);
        assertTrue(library.downloadTasks().isEmpty());
        assertTrue(library.cached(book.ids.get(0)));
    }

    @Test public void fiveBooksUseBoundedParallelismAndNoDuplicates() throws Exception {
        Library.Catalog first=catalog(4);
        for(int i=0;i<5;i++){
            String host="book"+i+".qidu.invalid";
            Library.Catalog book=new Library.Catalog("书"+i,"https://"+host+"/book",
                new JSONArray(first.rows.toString().replace(Source.DEMO,host)),Library.sourceId(host,"规则"));
            assertEquals(4,library.enqueueDownloads(book,List.of(0,2,1,3,2)));
        }
        AtomicInteger count=new AtomicInteger(),peak=new AtomicInteger();
        java.util.Set<String> started=java.util.concurrent.ConcurrentHashMap.newKeySet();
        CountDownLatch entered=new CountDownLatch(3),release=new CountDownLatch(1);
        queue=new DownloadQueue(library,()->{},(store,task)->{
            peak.accumulateAndGet(count.incrementAndGet(),Math::max);
            if(!started.add(task.id))throw new Source.Invalid("重复下载");
            entered.countDown();
            release.await(2,TimeUnit.SECONDS);
            writeCachedChapter(store,task);
            count.decrementAndGet();
        });
        assertEquals(3,queue.limit());
        queue.start();
        assertTrue(entered.await(2,TimeUnit.SECONDS));
        release.countDown();
        assertTrue(await(()->allInState(Library.DOWNLOAD_COMPLETED)));
        assertEquals(3,peak.get());
        assertEquals(20,started.size());
    }

    @Test public void processRestartResumesOnlyOutstandingTasks() throws Exception {
        Library.Catalog book=catalog(3);
        library.enqueueDownloads(book,List.of(0,1,2));
        Library.DownloadTask done=library.nextDownloadTask();
        writeCachedChapter(library,done);
        library.completeDownload(done.id);
        assertNotNull(library.nextDownloadTask());
        library.close();
        library=new Library(context);
        AtomicInteger count=new AtomicInteger();
        queue=new DownloadQueue(library,()->{},(store,task)->{
            count.incrementAndGet();writeCachedChapter(store,task);
        });
        queue.start();
        assertTrue(await(()->allInState(Library.DOWNLOAD_COMPLETED)));
        assertEquals(2,count.get());
        assertEquals(0,library.enqueueDownloads(book,List.of(0,1,2)));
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
