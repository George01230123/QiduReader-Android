// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,qualifiers="w360dp-h720dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ReaderUiTest {
    Main m;
    ActivityController<? extends Main> controller;
    @Before public void setup()throws Exception{
        Class<? extends Main> type=Class.forName(BuildConfig.APPLICATION_ID.endsWith(".full")?
            "io.qidu.FullMain":"io.qidu.Main").asSubclass(Main.class);
        controller=Robolectric.buildActivity(type).setup();
        m=controller.get();
    }
    @After public void stop(){if(controller!=null)controller.pause().stop().destroy();}
    TextView find(View view,String name){
        if(view instanceof TextView&&name.contentEquals(((TextView)view).getText()))return (TextView)view;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){
                TextView hit=find(group.getChildAt(i),name);if(hit!=null)return hit;
            }
        }
        return null;
    }
    TextView findStartingWith(View view,String prefix){
        if(view instanceof TextView&&((TextView)view).getText().toString().startsWith(prefix))return (TextView)view;
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++){
            TextView hit=findStartingWith(group.getChildAt(i),prefix);if(hit!=null)return hit;
        }}
        return null;
    }
    void draw(){
        for(int i=0;i<4;i++){
            m.page.measure(View.MeasureSpec.makeMeasureSpec(720,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1280,View.MeasureSpec.EXACTLY));
            m.page.layout(0,0,720,1280);
            m.page.getViewTreeObserver().dispatchOnPreDraw();
        }
        assertFalse(m.locked);
    }
    Pages book(String content)throws Exception{
        File dir=Files.createTempDirectory("qidu").toFile();
        Files.write(new File(dir,"raw").toPath(),content.getBytes(StandardCharsets.UTF_8));
        Book.build(dir,"sample.txt","UTF-8");
        m.id="test";m.book=Book.open(dir);m.render(0);draw();
        return (Pages)m.list;
    }
    void swipe(Pages pages,int x,int y,int dx,int dy){
        long start=android.os.SystemClock.uptimeMillis();
        for(int i=0;i<=4;i++){
            MotionEvent e=MotionEvent.obtain(start,start+50*i,i==0?0:i==4?1:2,x+i*dx/4,y+i*dy/4,0);
            pages.dispatchTouchEvent(e);e.recycle();
        }
        draw();
    }
    void capture(View view,String name){
        if(!Boolean.getBoolean("qidu.capture"))return;
        File dir=new File("build/reader-screens");dir.mkdirs();
        android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(view.getWidth(),view.getHeight(),android.graphics.Bitmap.Config.ARGB_8888);
        view.draw(new android.graphics.Canvas(bitmap));
        try(FileOutputStream out=new FileOutputStream(new File(dir,name+".png"))){
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
        }catch(IOException e){throw new AssertionError(e);}
    }
    @Test public void shelfShowsSourcesAndModes(){
        draw();
        capture(m.page,"shelf");
        TextView source=find(m.page,"书源");assertNotNull(source);
        assertTrue(source.getWidth()>0);source.performClick();
        if(BuildConfig.APPLICATION_ID.endsWith(".full")){
            View management=m.panel.getWindow().getDecorView();
            assertNotNull(find(management,"本地 JSON"));
            assertNotNull(find(management,"书源仓库"));
            assertNotNull(find(management,"导出规则 JSON"));
            assertNotNull(findStartingWith(management,"共 "));
            m.closePanel();
        }else{
            android.app.AlertDialog dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            if(dialog!=null){assertTrue(dialog.isShowing());dialog.dismiss();}
            else{
                android.content.Intent intent=Shadows.shadowOf(m).getNextStartedActivity();
                assertEquals("io.qidu.full",intent.getComponent().getPackageName());
                assertTrue(intent.getBooleanExtra("showSources",false));
            }
        }
        m.homeSettings();
        View panel=m.panel.getWindow().getDecorView();
        if(BuildConfig.APPLICATION_ID.endsWith(".full")){
            assertNotNull(find(m.page,"＋ 添加书源或试读示例"));
            assertNotNull(find(panel,"Full · 书源版  "+BuildConfig.VERSION_NAME));
        }else{
            assertNotNull(find(panel,"下载 Full 书源版"));
            assertTrue(Main.FULL_APK.endsWith("QiduReader-Full-0.4.0-preview07.apk"));
        }
        assertTrue(((RadioButton)find(panel,"左右翻页")).isChecked());
        panel.measure(View.MeasureSpec.makeMeasureSpec(720,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1280,View.MeasureSpec.AT_MOST));
        panel.layout(0,0,720,panel.getMeasuredHeight());panel.jumpDrawablesToCurrentState();capture(panel,"settings");
        find(panel,"上下滚动").performClick();assertEquals(1,m.mode());
        find(panel,"左右翻页").performClick();assertEquals(2,m.mode());
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,m.getRequestedOrientation());
    }
    @Test public void turnOnePageWithoutRotation()throws Exception{
        Pages p=book("第一章 开始\n"+"山路很长，远处有灯光。".repeat(500)+"\n第二章 终点\n完");
        capture(m.page,"reader");
        assertTrue(p.getHeight()>p.getWidth());
        assertEquals(Configuration.ORIENTATION_PORTRAIT,m.getResources().getConfiguration().orientation);
        swipe(p,350,750,0,-440);assertEquals(0,m.current());
        swipe(p,580,350,-420,0);int second=m.current();assertTrue(second>0);
        m.marks.toggle();assertNotNull(m.marks.find(second));
        swipe(p,130,400,440,0);assertEquals(0,m.current());
        p.turn(1);draw();assertEquals(second,m.current());
        m.jumpBookmark(m.marks.find(second));draw();assertEquals(second,m.current());
    }
    @Test public void oldLandscapePreferenceIsNowPaging()throws Exception{
        m.prefs.edit().putInt("readingMode",2).apply();
        Pages p=book("第一章 出发\n"+"长街上空空荡荡。".repeat(100));
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,m.getRequestedOrientation());
        assertTrue(p.getHeight()>p.getWidth());
        m.menu();
        find(m.panel.getWindow().getDecorView(),"翻页").performClick();
        find(m.panel.getWindow().getDecorView(),"上下滚动").performClick();
        draw();assertEquals(1,m.mode());assertEquals(0,m.current());
        m.shelf();draw();assertNotNull(find(m.page,"书源"));
    }
    @Test public void longTextHasNoGapsOrDuplicateLines()throws Exception{
        Pages p=book("第一章 风声\n"+"每一行都应当只出现一次。".repeat(420));
        int turns=0;
        java.util.List<Integer> sequence=new java.util.ArrayList<>();
        while(turns++<100){
            int here=m.current();
            sequence.add(here);
            int cut=p.boundary(),next=m.book.length;
            for(int i=0;i<p.getChildCount();i++){
                View view=p.getChildAt(i);
                if(!(view instanceof TextView)||view.getBottom()<=cut)continue;
                TextView t=(TextView)view;
                android.text.Layout layout=t.getLayout();
                int top=t.getTop()+t.getTotalPaddingTop();
                int line=layout.getLineForVertical(Math.max(0,cut-top));
                next=m.book.rows.get(i+p.getFirstVisiblePosition()).start+layout.getLineStart(line);
                break;
            }
            p.turn(1);draw();
            if(here==m.current()){assertEquals(m.book.length,next);break;}
            assertTrue(m.current()>here);
            if(next<m.book.length)assertEquals(next,m.current());
        }
        assertTrue(turns>5&&turns<100);
        for(int i=sequence.size()-2;i>=0;i--){
            p.turn(-1);draw();assertEquals(sequence.get(i).intValue(),m.current());
        }
    }
    @Test public void shortChaptersAndFinalPage()throws Exception{
        Pages p=book("第一章 一\n内容一\n第二章 二\n内容二\n第三章 三\n内容三");
        assertEquals(3,m.book.chapters.length);
        for(int i=1;i<3;i++){
            p.turn(1);draw();
            assertEquals(m.book.rows.get(m.book.chapters[i]).start,m.current());
        }
        int end=m.current();p.turn(1);draw();assertEquals(end,m.current());
        p.turn(-1);draw();assertEquals(m.book.rows.get(m.book.chapters[1]).start,m.current());
        m.render(end);draw();p=(Pages)m.list;p.turn(-1);draw();
        assertEquals(m.book.rows.get(m.book.chapters[1]).start,m.current());
    }
}
