package io.qidu;
import static org.junit.Assert.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;

@RunWith(RobolectricTestRunner.class)
public class BatchDownloadTest {
    Library library;
    DownloadQueue queue;
    @Before public void open(){library=new Library(RuntimeEnvironment.getApplication());}
    @After public void close(){if(queue!=null)queue.close(library::close);else library.close();}
    @Test public void hundred()throws Exception{download(100);}
    @Test public void thousand()throws Exception{download(1000);}
    @Test public void fiveThousand()throws Exception{download(5000);}
    void download(int n)throws Exception{
        Library.Catalog c=DownloadQueueTest.catalog(n);
        List<Integer> all=ChapterSelection.choose(c,0,0,0,"");
        assertEquals(n,library.enqueueDownloads(c,all));
        AtomicInteger calls=new AtomicInteger();
        queue=new DownloadQueue(library,()->{},(store,task)->{
            int i=c.positions.get(task.id);
            calls.incrementAndGet();
            store.saveChapter(c,i,task.id,"离线测试正文，这是一段用于核对保存和恢复的独立文本。编号 "+i,c.sourceId,false);
        });
        queue.start();
        long limit=System.nanoTime()+TimeUnit.MINUTES.toNanos(6);
        while(!queue.isIdle()&&System.nanoTime()<limit)Thread.sleep(20);
        assertTrue(queue.isIdle());
        assertEquals(n,calls.get());
        assertEquals(0,library.enqueueDownloads(c,all));
        for(Library.DownloadTask task:library.downloadTasks())assertEquals(task.error,"completed",task.state);
        for(int i:new int[]{0,n/2,n-1}){
            Book book=Book.open(new File(library.root,library.prepare(c,i)));
            StringBuilder content=new StringBuilder();
            for(int row=0;row<book.rows.size();row++)content.append(book.read(row));
            book.close();
            assertTrue(content.toString(),content.toString().contains("编号 "+i));
        }
    }
    @Test public void modesAndSafeRefresh()throws Exception{
        Library.Catalog c=DownloadQueueTest.catalog(600);
        int[] counts={600,1,600,5,1,595,100,500,594};
        for(int m=0;m<counts.length;m++)assertEquals(counts[m],ChapterSelection.choose(c,m,6,10,c.ids.get(5)).size());
        assertThrows(Source.Invalid.class,()->ChapterSelection.choose(c,3,0,12,""));
        library.storeComplete(c);
        assertThrows(Source.Invalid.class,()->library.storeComplete(DownloadQueueTest.catalog(100)));
        assertEquals(600,library.load(c.id).ids.size());
    }
    @Test public void realDemoRestartsAndSkipsOfflineCache()throws Exception{
        Source s=new Source(new JSONObject(Demo.json));library.saveSource(s,true);
        String url="https://sample.qidu.invalid/book";
        Library.Catalog c=new Library.Catalog("雨停以后",url,s.completeRows(url),s.id);
        library.storeComplete(c);
        library.prepare(c,0);
        assertEquals(2,library.enqueueDownloads(c,List.of(0,1,2)));
        library.nextDownloadTask();
        library.close();open();
        queue=new DownloadQueue(library,()->{});queue.start();
        assertTrue(DownloadQueueTest.await(()->queue.isIdle()));
        for(Library.DownloadTask task:library.downloadTasks())assertEquals(task.error,"completed",task.state);
        library.removeSource(s.id);
        for(int i=0;i<3;i++)Book.open(new File(library.root,library.prepare(c,i))).close();
        assertEquals(0,library.enqueueDownloads(c,List.of(0,1,2)));
    }
    @Test public void duplicateContentAndReplacementFailurePreserveCache()throws Exception{
        Library.Catalog c=DownloadQueueTest.catalog(2);
        library.enqueueDownloads(c,List.of(1,0));
        Library.DownloadTask first=library.nextDownloadTask();
        assertEquals(c.ids.get(0),first.id);
        String body="清晨的第一缕阳光照在窗台上，今天又是新的一天。";
        library.saveChapter(c,0,first.id,body,c.sourceId,false);library.completeDownload(first.id);
        Library.DownloadTask second=library.nextDownloadTask();
        assertThrows(Source.Invalid.class,()->library.saveChapter(c,1,second.id,body,c.sourceId,false));
        library.failDownload(second.id,"内容重复");
        library.retryChapter(first.id);assertTrue(library.nextDownloadTask().replace);
        assertThrows(Source.Invalid.class,()->library.saveChapter(c,0,first.id,"",c.sourceId,true));
        Book old=Book.open(new File(library.root,first.id));
        assertTrue(old.read(old.rows.size()-1).contains("阳光"));old.close();
        assertThrows(Source.Invalid.class,()->library.space(Library.LIMIT));
    }
    @Test public void alternateRetryAndFailureBatch()throws Exception{
        Source source=new Source(new JSONObject(Demo.json));library.saveSource(source,true);
        String url="https://sample.qidu.invalid/book";
        Library.Catalog other=new Library.Catalog("雨停以后",url,source.completeRows(url),source.id);
        Library.Catalog original=new Library.Catalog(other.title,url,other.rows,"unavailable");
        library.storeComplete(other);
        library.enqueueDownloads(original,List.of(0,1));
        queue=new DownloadQueue(library,()->{});queue.start();
        assertTrue(DownloadQueueTest.await(queue::isIdle));
        for(Library.DownloadTask task:library.downloadTasks()){
            assertEquals("failed",task.state);assertFalse(task.error.isEmpty());
            library.setAlternate(task.id,other);
        }
        queue.retryFailed();assertTrue(DownloadQueueTest.await(queue::isIdle));
        for(Library.DownloadTask task:library.downloadTasks()){
            assertEquals("completed",task.state);assertTrue(library.cached(task.id));
        }
    }
    @Test public void storageExhaustionPausesBacklog()throws Exception{
        library.enqueueDownloads(DownloadQueueTest.catalog(3),List.of(0,1,2));
        queue=new DownloadQueue(library,()->{},(store,task)->{throw new Library.StorageFull();});
        queue.setLimit(1);queue.start();
        assertTrue(DownloadQueueTest.await(queue::isIdle));
        assertEquals(2,library.downloadTasks().stream().filter(t->"paused".equals(t.state)).count());
    }
    @Test public void mergedChaptersUseActualSourceAndKeepReaderIdentity()throws Exception{
        Source s=new Source(new JSONObject(Demo.json));library.saveSource(s,true);
        JSONArray primary=new JSONArray().put(new JSONObject().put("name","第一章 末班车").put("url","https://a.example/a"))
            .put(new JSONObject().put("name","第三章 潮汐").put("url","https://a.example/b"));
        Library.Catalog a=new Library.Catalog("雨停以后","https://a.example/book",primary,"original");
        String url="https://sample.qidu.invalid/book";
        Library.Catalog b=new Library.Catalog(a.title,url,s.completeRows(url),s.id);
        library.storeComplete(a);
        library.db.edit().putString("last:"+a.id,a.ids.get(1)).commit();
        Library.Catalog merged=new Library.Catalog(a.title,a.url,TocRepair.merge(a,b),a.sourceId,a.id).report("补章检测");
        library.storeComplete(merged);
        library.close();open();
        Library.Catalog saved=library.load(a.id);
        assertEquals(3,saved.ids.size());
        assertEquals(saved.ids.get(2),library.str("last:"+a.id));
        assertEquals("补章检测",saved.inspection);
        assertEquals(1,library.enqueueDownloads(saved,List.of(1)));
        queue=new DownloadQueue(library,()->{});queue.start();
        assertTrue(DownloadQueueTest.await(queue::isIdle));
        assertEquals("completed",library.downloadTasks().get(0).state);
        assertEquals(s.id,android.database.DatabaseUtils.stringForQuery(library.sourceDb,"SELECT source_id FROM chapter_hashes WHERE chapter_id=?",new String[]{saved.ids.get(1)}));
        library.removeSource(s.id);
        Book.open(new File(library.root,library.prepare(saved,1))).close();
    }
    @Test public void sameTitleDistinctBodiesSurvive()throws Exception{
        Library.Catalog book=TocAuditTest.book("a.example","第1章 同名","第1章 同名");
        assertEquals(2,library.enqueueDownloads(book,List.of(0,1)));
        for(int i=0;i<2;i++){
            Library.DownloadTask task=library.nextDownloadTask();
            library.saveChapter(book,i,task.id,"两个不同版本的同名章节，分别使用独立链接，正文编号 "+i,book.sourceId,false);
            library.completeDownload(task.id);
        }
        for(String key:book.ids)assertTrue(library.cached(key));
    }
    @Test public void adjacentCacheReadsOnlyLocalChapters()throws Exception{
        Source source=new Source(new JSONObject(Demo.json));library.saveSource(source,true);
        String url="https://sample.qidu.invalid/book";
        Library.Catalog c=new Library.Catalog("雨停以后",url,source.completeRows(url),source.id);
        library.storeComplete(c);library.prepare(c,2);
        library.removeSource(source.id);
        NearbyChapters nearby=new NearbyChapters();
        nearby.warm(library,c,1);Main.io.submit(()->{}).get(5,TimeUnit.SECONDS);
        assertFalse(library.cached(c.ids.get(0)));
        String key=c.ids.get(2);
        Book ready=nearby.take(key,new File(library.root,key));
        assertNotNull(ready);assertTrue(ready.read(0).contains("潮汐"));ready.close();
        nearby.clear();
    }
}
