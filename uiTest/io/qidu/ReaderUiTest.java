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
    @Test public void disclaimerIsAvailableOffline(){
        m.homeSettings();
        find(m.panel.getWindow().getDecorView(),"法律免责声明").performClick();
        android.app.AlertDialog dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        TextView message=dialog.findViewById(android.R.id.message);
        assertTrue(message.getText().toString().contains("依法不得免除的责任"));
        assertTrue(message.getText().toString().contains("GPL-3.0-only"));
        assertFalse(message.getText().toString().contains("**"));
        dialog.dismiss();assertTrue(m.panel.isShowing());
    }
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
            assertNotNull(find(m.page,"在线找书 · 原生与官网来源"));
            assertNotNull(find(panel,"Full · 书源版  "+BuildConfig.VERSION_NAME));
        }else{
            assertNotNull(find(panel,"下载 Full 书源版"));
            assertTrue(Main.FULL_APK.endsWith("QiduReader-Full-0.4.2.apk"));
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
    @Test public void rapidChangesRetainVisiblePositionAndReader()throws Exception{
        Pages p=book("第一章 林间\n"+"沿着山脊向前走，远处是苍翠的树林。\n".repeat(1800));
        for(int i=0;i<4;i++){p.turn(1);draw();}
        int here=m.current();
        assertTrue(here>0);
        m.menu();m.typography();
        for(String theme:ReaderThemes.IDS){
            m.style.theme=theme;m.styleChanged();draw();
            assertSame(p,m.list);assertEquals(here,m.current());
            assertEquals(m.palette[0],m.paper);
        }
        for(int i=0;i<35;i++){
            m.style.size=14+i%22;m.style.margin=8+i;m.style.line=135+i;
            m.style.indent=i%4;m.style.vertical=i;m.style.width=90-i%20;
            m.style.font=i%2==0?"serif":"mono";m.styleChanged();
        }
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(150));
        draw();
        assertSame(p,m.list);assertEquals(here,m.current());assertTrue(m.panel.isShowing());
        assertEquals(here,m.prefs.getInt("testpos",-1));
        int index=m.book.find(here);
        TextView visible=(TextView)p.getChildAt(index-p.getFirstVisiblePosition());
        int line=visible.getLayout().getLineForOffset(here-m.book.rows.get(index).start);
        int y=visible.getTop()+visible.getTotalPaddingTop()+visible.getLayout().getLineTop(line);
        assertTrue("anchor top "+y,y>=-1&&y<p.boundary());
        m.closePanel();p.turn(1);draw();assertTrue(m.current()>here);
    }
    @Test public void indentationAndSpacingDoNotChangeRawOffsets(){
        String raw="山风吹过。\n秋日午后。\n再向前行。";
        android.text.Spanned text=(android.text.Spanned)ReaderTypography.format(raw,true,28,10);
        assertEquals(raw,text.toString());
        assertEquals(2,text.getSpans(0,raw.length(),android.text.style.LeadingMarginSpan.class).length);
        assertEquals(2,text.getSpans(0,raw.length(),android.text.style.LineHeightSpan.class).length);
    }
    @Test public void longPressUsesSelectionColorsAndDoesNotChangePosition()throws Exception{
        Pages reader=book("第一章 月光\n山上的松树。\n一座小小的房子。");
        int pos=m.current();
        TextView body=(TextView)reader.getChildAt(1);
        m.selectText(body,12,15);
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        TextView copy=findStartingWith(m.panel.getWindow().getDecorView(),"山上的松树");
        assertNotNull(copy);assertTrue(copy.isTextSelectable());
        assertEquals(m.palette[4],copy.getHighlightColor());
        android.text.Spannable text=(android.text.Spannable)copy.getText();
        android.text.Selection.setSelection(text,1,4);
        assertEquals(m.palette[3],text.getSpans(1,4,android.text.style.ForegroundColorSpan.class)[0].getForegroundColor());
        m.closePanel();assertEquals(pos,m.current());
    }
    @Test public void hugeTextAndRepeatedSettingsSurviveRestart()throws Exception{
        Pages reader=book("第一章 开始\n"+"穿过石桥看见月亮。".repeat(15000));
        m.render(61012);draw();
        m.style.font="zcool";m.style.size=29;m.style.width=65;m.style.line=185;
        m.style.margin=41;m.style.letter=4;m.style.vertical=40;m.style.paragraph=16;
        m.styleChanged();
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(150));draw();
        int position=m.current();
        assertEquals(61012,position);
        m.save();
        String geometry=m.style.geometry();
        m.render(m.prefs.getInt("testpos",0));draw();
        assertEquals(geometry,m.style.geometry());assertEquals(position,m.current());
        ((Pages)m.list).turn(1);draw();assertTrue(m.current()>position);
    }
    @Test public void epubKeepsMarksAndPositionWhenStyleChanges()throws Exception{
        File dir=Files.createTempDirectory("reader-epub").toFile();
        try(InputStream in=getClass().getResourceAsStream("/sample.epub")){
            Files.copy(in,new File(dir,"raw").toPath());
        }
        Book.build(dir,"sample.epub",null);
        m.id="epub";m.book=Book.open(dir);
        int selected=-1;
        for(int i=0;i<m.book.rows.size();i++){
            Book.Row r=m.book.rows.get(i);
            if(r.marks!=null&&!r.marks.isEmpty()){selected=i;break;}
        }
        assertTrue(selected>=0);
        int position=m.book.rows.get(selected).start;
        m.render(position);draw();
        m.style.font="serif";m.style.indent=2;m.style.paragraph=16;m.style.align=2;
        m.style.titleAlign=1;m.style.titleSize=30;m.styleChanged();
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(150));draw();
        assertEquals(position,m.current());
        TextView text=(TextView)m.list.getAdapter().getView(selected,null,m.list);
        assertEquals(m.book.read(selected),text.getText().toString());
        assertTrue(text.getText() instanceof android.text.Spanned);
        assertTrue(((android.text.Spanned)text.getText()).getSpans(0,text.length(),android.text.style.CharacterStyle.class).length>0);
    }
    @Test public void scrollModeKeepsMidChapterThroughMixedReflows()throws Exception{
        m.prefs.edit().putInt("readingMode",1).apply();
        Pages p=book("第一章 初夏\n"+"树影落在石阶上，蝉声忽近忽远。\n".repeat(1500));
        p.scrollListBy(700);draw();
        int anchor=m.current();assertTrue(anchor>0);
        m.menu();m.typography();
        for(int n:new int[]{28,18,32,24}){
            m.style.size=n;m.style.vertical=n;m.style.width=86;m.style.font="serif";m.styleChanged();
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(80));draw();
            assertEquals(anchor,m.current());
        }
        m.style.size=22;m.styleChanged();m.closePanel();
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100));draw();
        assertEquals(anchor,m.current());assertEquals(anchor,m.prefs.getInt("testpos",-1));
    }

    @Test public void progressHistoryAndRestart()throws Exception{
        book("第一章 开始\n"+"松涛中的小屋。".repeat(900)+"\n第二章 再会\n明月照山岗。");
        m.render(312);draw();
        m.menu();find(m.panel.getWindow().getDecorView(),"进度").performClick();
        View sheet=m.panel.getWindow().getDecorView();
        SeekBar slider=sheet.findViewWithTag("progress-slider");
        slider.setProgress(6250);
        find(sheet,"跳转").performClick();draw();
        int dest=ReaderNavigation.target(m.book.length,62.5);
        assertEquals(dest,m.current());
        assertEquals(312,m.navigation.previous().optInt("pos"));
        m.records=new ReaderRecords(m);
        m.navigation.returnToLast();draw();assertEquals(312,m.current());
        m.jumpTo(m.book.chapters[1]);draw();
        assertEquals(m.book.rows.get(m.book.chapters[1]).start,m.current());
        m.goBack();draw();assertEquals(312,m.current());
    }
    @Test public void tocResolvesOriginalOrdinalAndTitle()throws Exception{
        book("第一章 山\n第一行\n第二章 河\n第二行\n第三章 Chapter 12\n末行");
        m.toc();
        View sheet=m.panel.getWindow().getDecorView();
        EditText query=(EditText)find(sheet,"");
        query.setText("2");
        assertNotNull(find(sheet,"关闭"));
        assertTrue(ReaderNavigation.matches("第二章 河",2,"2"));
        assertFalse(ReaderNavigation.matches("第三章 Chapter 12",3,"2"));
        assertTrue(ReaderNavigation.matches("第三章 Chapter 12",3,"chapter"));
        m.closePanel();
    }
    @Test public void percentBoundsAndSurrogateSafety()throws Exception{
        assertEquals(0,ReaderNavigation.target(200,0));
        assertEquals(199,ReaderNavigation.target(200,100));
        assertEquals(-1,ReaderNavigation.target(200,Double.NaN));
        assertEquals(-1,ReaderNavigation.target(200,-1));
        assertEquals(-1,ReaderNavigation.target(200,101));
        book("第一章 日出\n山🌄海\n"+"白昼".repeat(900));
        int start=m.book.rows.get(1).start;
        m.navigation.jump(start+2);draw();assertEquals(start+1,m.current());
    }
    @Test public void exitBesideBookmarkSavesProgress()throws Exception{
        book("第一章 山林\n"+"晨雾落在山谷里。".repeat(900));
        m.render(312);draw();
        ViewGroup bar=(ViewGroup)m.marks.ribbon.getParent();
        View arrow=bar.getChildAt(0);
        assertEquals("退出阅读，返回书架",arrow.getContentDescription());
        assertTrue(arrow.getRight()<=m.marks.ribbon.getLeft());
        int before=m.current();
        assertTrue(arrow.performClick());assertNull(m.book);
        assertEquals(before,m.prefs.getInt("testpos",-1));
    }
    @Test public void readerMenuExposesMoreSettings()throws Exception{
        Pages p=book("第一章 设置\n正文。");
        m.menu();
        TextView more=find(m.panel.getWindow().getDecorView(),"更多设置");
        assertNotNull(more);more.performClick();
        assertNotNull(find(m.panel.getWindow().getDecorView(),"设置"));
        m.closePanel();
    }

}
