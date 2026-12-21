// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.graphics.*;
import android.os.SystemClock;
import android.view.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,qualifiers="w360dp-h720dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ReaderMotionTest {
    final ReaderUiTest ui=new ReaderUiTest();
    Main m;
    Pages pages;
    @Before public void init()throws Exception{
        ui.setup();m=ui.m;
        pages=ui.book("第一章 夜色\n"+"人们在路边听到雨声，风吹过竹林。\n".repeat(1850));
    }
    @After public void end(){ui.stop();}
    void mode(int n){
        int here=m.current();
        m.chooseMode();
        ui.find(m.panel.getWindow().getDecorView(),ReaderMotion.modes[n]).performClick();
        ui.draw();pages=(Pages)m.list;
        assertEquals(n,pages.motion.effect);assertEquals(here,m.current());
    }
    @Test public void effectsKeepExactAnchorAndPaintBothDirections(){
        Canvas c=new Canvas(Bitmap.createBitmap(720,1280,Bitmap.Config.ARGB_8888));
        pages.turn(1);ui.draw();
        for(int effect:new int[]{3,4,5,1,6,2,5,4,3,2}){
            mode(effect);int at=m.current();
            if(m.mode()==1)continue;
            pages.turn(1);ui.draw();assertTrue(m.current()>at);
            pages.draw(c);SystemClock.sleep(100);pages.draw(c);
            pages.turn(-1);ui.draw();assertEquals(at,m.current());
            pages.draw(c);SystemClock.sleep(140);pages.draw(c);
            SystemClock.sleep(800);pages.draw(c);
        }
    }
    @Test public void gesturesRespectSystemEdgeAndRestoreDefaults(){
        m.prefs.edit().putInt("gesture.7",1).putInt("gesture.6",2).apply();
        ui.swipe(pages,8,400,460,0);assertEquals(0,m.current());
        ui.swipe(pages,280,670,0,-340);int here=m.current();assertTrue(here>0);
        ui.swipe(pages,180,400,460,0);assertTrue(m.current()>here);
        ReaderMotion.configure(m);
        ui.find(m.panel.getWindow().getDecorView(),"恢复默认手势").performClick();
        assertEquals(0,ReaderMotion.setting(m,7));assertEquals(1,ReaderMotion.setting(m,6));
    }
    void tap(long time){
        for(int i=0;i<2;i++){
            MotionEvent e=MotionEvent.obtain(time,time+20*i,i,570,410,0);
            pages.dispatchTouchEvent(e);e.recycle();
        }
    }
    @Test public void doubleTapDoesNotTurnTwoPages(){
        m.prefs.edit().putInt("gesture.3",4).apply();
        m.taps=pages.motion.detector();
        long start=SystemClock.uptimeMillis();tap(start);tap(start+112);ui.draw();
        assertNotNull(m.marks.find(0));assertEquals(0,m.current());
    }
    @Test public void autoScrollStopsForPanelAndWhenPaused(){
        mode(ReaderMotion.AUTO);
        pages.motion.paused=true; // Robolectric drains frame callbacks while granting focus.
        ui.controller.windowFocusChanged(true);ui.draw();assertTrue(pages.motion.ready());
        assertTrue(pages.hasWindowFocus());
        pages.motion.paused=false;
        pages.motion.lastTick=SystemClock.uptimeMillis()-80;
        int y=pages.getChildAt(0).getTop();pages.motion.step();
        assertTrue(pages.getChildAt(0).getTop()<y);
        m.chooseMode();
        ui.find(m.panel.getWindow().getDecorView(),"暂停自动滚动").performClick();
        assertTrue(pages.motion.paused);assertFalse(pages.getKeepScreenOn());
        m.chooseMode();
        ui.find(m.panel.getWindow().getDecorView(),"继续自动滚动").performClick();
        assertFalse(pages.motion.paused);
        ui.controller.windowFocusChanged(false);assertFalse(pages.getKeepScreenOn());
    }
    @Test public void volumeDisabledByDefaultAndReversible(){
        ui.controller.windowFocusChanged(true);ui.draw();assertTrue(pages.motion.ready());
        KeyEvent down=new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_VOLUME_DOWN);
        assertFalse(pages.motion.volume(down));
        m.prefs.edit().putInt("gesture.5",1).apply();
        assertTrue(pages.motion.volume(down));
        ui.draw();assertTrue(m.current()>0);
        m.prefs.edit().putInt("gesture.5",2).apply();
        assertTrue(pages.motion.volume(down));ui.draw();assertEquals(0,m.current());
        m.menu();assertFalse(pages.motion.volume(down));
    }
    @Test public void edgeTapIsConfigurableAndSafeByDefault(){
        long now=SystemClock.uptimeMillis();
        MotionEvent down=MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,2,420,0);
        MotionEvent up=MotionEvent.obtain(now,now+40,MotionEvent.ACTION_UP,2,420,0);
        pages.dispatchTouchEvent(down);pages.dispatchTouchEvent(up);down.recycle();up.recycle();
        assertNull(m.panel);
        m.prefs.edit().putInt("gesture.8",3).apply();
        m.taps=pages.motion.detector();
        now=SystemClock.uptimeMillis();
        down=MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,2,420,0);
        up=MotionEvent.obtain(now,now+40,MotionEvent.ACTION_UP,2,420,0);
        pages.dispatchTouchEvent(down);pages.dispatchTouchEvent(up);down.recycle();up.recycle();
        assertNotNull(m.panel);
        m.closePanel();
    }

}
