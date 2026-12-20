// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.app.AlertDialog;
import android.app.Dialog;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,qualifiers="w360dp-h720dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ReaderStylePanelTest {
    private Main main;
    private ActivityController<? extends Main> controller;
    private Dialog dialog;
    private View root;
    @Before public void open()throws Exception{
        Class<? extends Main> type=Class.forName(BuildConfig.APPLICATION_ID.endsWith(".full")?
            "io.qidu.FullMain":"io.qidu.Main").asSubclass(Main.class);
        controller=Robolectric.buildActivity(type).setup();main=controller.get();
        File dir=Files.createTempDirectory("qidu-layout").toFile();
        Files.write(new File(dir,"raw").toPath(),("第一章 风声\n"+"小路尽头的灯亮了，山间的风吹过树梢。\n".repeat(100)).getBytes(StandardCharsets.UTF_8));
        Book.build(dir,"sample.txt","UTF-8");
        main.id="panel-test";main.book=Book.open(dir);main.render(0);
        frames();
        main.typography();
        dialog=main.panel;
        root=dialog.getWindow().getDecorView();
    }
    @After public void close(){if(controller!=null)controller.pause().stop().destroy();}
    private void frames(){
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250));
        for(int i=0;i<5;i++){
            main.page.measure(View.MeasureSpec.makeMeasureSpec(720,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1280,View.MeasureSpec.EXACTLY));
            main.page.layout(0,0,720,1280);
            main.page.getViewTreeObserver().dispatchOnPreDraw();
        }
    }
    private View find(View parent,String text){
        if(text.contentEquals(parent.getContentDescription()==null?"":parent.getContentDescription()))return parent;
        if(parent instanceof TextView&&text.contentEquals(((TextView)parent).getText()))return parent;
        if(parent instanceof ViewGroup){
            ViewGroup group=(ViewGroup)parent;
            for(int i=0;i<group.getChildCount();i++){
                View found=find(group.getChildAt(i),text);if(found!=null)return found;
            }
        }
        return null;
    }
    private void tap(String name){
        View view=find(root,name);assertNotNull(name,view);assertTrue(name,view.isEnabled());view.performClick();
    }
    @Test public void controlsApplyWithoutClosingPanel(){
        int initial=main.style.size;
        tap("增大字号");frames();
        assertEquals(initial+1,main.style.size);
        tap("排版");tap("增大首行缩进");tap("两端对齐");
        tap("页面");tap("增大上下边距");tap("减小页面宽度");
        frames();
        assertSame(dialog,main.panel);assertTrue(dialog.isShowing());
        assertEquals(1,main.style.indent);assertEquals(2,main.style.align);
        assertEquals(1,main.style.vertical);assertEquals(99,main.style.width);
        assertEquals(main.style.geometry(),main.settings.load("panel-test").geometry());
        tap("主题");tap("方案");tap("完成");assertFalse(dialog.isShowing());
    }
    @Test public void perBookProfileAndResetLeaveGlobalUnchanged(){
        int global=main.style.size;
        ReaderStyle saved=main.style.copy();saved.size=27;
        main.settings.saveProfile("夜读",saved);
        tap("方案");tap("仅应用于本书");tap("夜读");frames();
        assertTrue(main.settings.independent("panel-test"));
        assertEquals(27,main.style.size);assertEquals(global,main.settings.load("another").size);
        tap("恢复默认");
        AlertDialog prompt=ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(prompt.isShowing());
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).performClick();frames();
        assertEquals(new ReaderStyle().geometry(),main.style.geometry());
        assertEquals(27,main.settings.profile("夜读").size);
        tap("仅应用于本书");
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        frames();assertFalse(main.settings.independent("panel-test"));assertEquals(global,main.style.size);
    }
}
