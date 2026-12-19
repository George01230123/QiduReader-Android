package io.qidu;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import static org.junit.Assert.*;

@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(sdk=34,qualifiers="w360dp-h720dp-port-xhdpi")
public class DownloadManagerUiTest {
    Main main;
    ActivityController<? extends Main> controller;
    boolean full;

    @Before public void setup() throws Exception {
        full=BuildConfig.APPLICATION_ID.endsWith(".full");
        Class<? extends Main> type=Class.forName(full?"io.qidu.FullMain":"io.qidu.Main").asSubclass(Main.class);
        controller=Robolectric.buildActivity(type).setup();main=controller.get();
    }
    @After public void cleanup(){if(controller!=null)controller.pause().stop().destroy();}

    @Test public void fullDownloadManagerHasRealQueueControlsAndProgressExplanation() throws Exception {
        if(!full)return;
        invokeFull("downloadManager").invoke(main);
        View content=main.panel.getWindow().getDecorView();
        assertNotNull(find(content,"开始 / 继续"));
        assertNotNull(find(content,"暂停"));
        assertNotNull(find(content,"重试失败"));
        assertNotNull(find(content,"进度按章节计数。当前来源未提供可验证的字节进度，暂不显示速度或剩余时间。任务在应用运行期间串行处理，关闭应用后可手动继续。"));
        main.closePanel();
    }

    @Test public void chapterCatalogOffersDownloadSelection() throws Exception {
        if(!full)return;
        Class<?> library=Class.forName("io.qidu.Library"),catalogType=Class.forName("io.qidu.Library$Catalog");
        String sourceId=(String)library.getDeclaredMethod("sourceId",String.class,String.class).invoke(null,"sample.qidu.invalid","ui-test");
        org.json.JSONArray chapters=new org.json.JSONArray().put(new org.json.JSONObject().put("name","第一章").put("url","https://sample.qidu.invalid/chapter/1"));
        Object catalog=catalogType.getDeclaredConstructor(String.class,String.class,org.json.JSONArray.class,String.class)
            .newInstance("测试书","https://sample.qidu.invalid/book",chapters,sourceId);
        invokeFull("catalog",catalogType).invoke(main,catalog);
        View content=main.panel.getWindow().getDecorView();
        assertNotNull(find(content,"选章下载"));
        find(content,"选章下载").performClick();
        content=main.panel.getWindow().getDecorView();
        assertNotNull(find(content,"选择前 50 个未缓存章节"));
        assertNotNull(find(content,"加入下载队列"));
        find(content,"选择前 50 个未缓存章节").performClick();
        find(content,"加入下载队列").performClick();
        java.lang.reflect.Field taskField=Class.forName("io.qidu.FullMain").getDeclaredField("task");taskField.setAccessible(true);
        java.util.concurrent.Future<?> task=(java.util.concurrent.Future<?>)taskField.get(main);
        task.get(2,java.util.concurrent.TimeUnit.SECONDS);
        long deadline=android.os.SystemClock.uptimeMillis()+3000;
        while(android.os.SystemClock.uptimeMillis()<deadline){
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            if(main.panel!=null&&findContains(main.panel.getWindow().getDecorView(),"待下载 1")!=null)break;
            android.os.SystemClock.sleep(10);
        }
        assertNotNull("download panel text: "+texts(main.panel.getWindow().getDecorView()),findContains(main.panel.getWindow().getDecorView(),"待下载 1"));
        assertNotNull(find(main.panel.getWindow().getDecorView(),"测试书 · 第一章 · 待下载"));
        main.closePanel();
    }

    java.lang.reflect.Method invokeFull(String name,Class<?>... types)throws Exception{
        return invokeFullClass().getDeclaredMethod(name,types);
    }
    Class<?> invokeFullClass()throws Exception{return Class.forName("io.qidu.FullMain");}

    TextView find(View view,String text){
        if(view instanceof TextView&&text.contentEquals(((TextView)view).getText()))return (TextView)view;
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++){TextView found=find(group.getChildAt(i),text);if(found!=null)return found;}}
        return null;
    }
    TextView findContains(View view,String text){
        if(view instanceof TextView&&((TextView)view).getText().toString().contains(text))return (TextView)view;
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++){TextView found=findContains(group.getChildAt(i),text);if(found!=null)return found;}}
        return null;
    }
    String texts(View view){
        StringBuilder out=new StringBuilder();
        if(view instanceof TextView)out.append(((TextView)view).getText()).append(" | ");
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)out.append(texts(group.getChildAt(i)));}
        return out.toString();
    }
}
