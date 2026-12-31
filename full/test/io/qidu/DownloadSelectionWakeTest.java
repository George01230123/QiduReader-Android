package io.qidu;

import java.util.List;
import java.util.concurrent.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import static org.junit.Assert.*;

@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(sdk=34)
public class DownloadSelectionWakeTest {
    @Test public void manualSelectionWakesIdleQueueWithoutResumingPausedBooks()throws Exception{
        ActivityController<FullMain> controller=Robolectric.buildActivity(FullMain.class).setup();
        FullMain screen=controller.get();DownloadQueue controlled=null;
        try{
            screen.downloadQueue.close();
            Library.Catalog paused=catalog("paused-book"),fresh=catalog("selected-book");
            screen.library.enqueueDownloads(paused,List.of(0));screen.library.pauseQueuedDownloads();
            controlled=new DownloadQueue(screen.library,()->{},DownloadQueueTest::writeCachedChapter);
            screen.downloadQueue=controlled;controlled.start();
            java.lang.reflect.Field field=DownloadQueue.class.getDeclaredField("dispatcher");field.setAccessible(true);
            ((ScheduledExecutorService)field.get(controlled)).submit(()->{}).get(2,TimeUnit.SECONDS);

            screen.enqueueDownloads(fresh,List.of(0));
            android.app.AlertDialog rights=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(rights.isShowing());
            android.widget.Button approve=rights.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
            assertEquals("确认有权下载",approve.getText().toString());
            approve.performClick();
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            screen.task.get(2,TimeUnit.SECONDS);
            assertTrue("New manual selection must start without continue-all",DownloadQueueTest.await(()->
                screen.library.downloadTasks().stream().anyMatch(t->t.catalogId.equals(fresh.id)&&t.state.equals(Library.DOWNLOAD_COMPLETED))));
            assertTrue("Existing paused book must stay paused",screen.library.downloadTasks().stream()
                .anyMatch(t->t.catalogId.equals(paused.id)&&t.state.equals(Library.DOWNLOAD_PAUSED)));
        }finally{
            if(controlled!=null)controlled.close();
            screen.closePanel();controller.pause().stop().destroy();
        }
    }
    private Library.Catalog catalog(String name)throws Exception{
        return new Library.Catalog(name,"https://sample.qidu.invalid/"+name,new JSONArray().put(new JSONObject()
            .put("name","第一章 测试").put("url","https://sample.qidu.invalid/"+name+"/1")),Library.sourceId(Source.DEMO,"队列测试"));
    }
}
