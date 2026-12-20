// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.app.AlertDialog;
import android.content.*;
import android.os.Looper;
import android.text.*;
import android.text.style.BackgroundColorSpan;
import android.view.*;
import android.widget.*;
import java.io.*;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,qualifiers="w360dp-h720dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ReaderNotesTest {
    final ReaderUiTest ui=new ReaderUiTest();
    Main m;
    @Before public void init()throws Exception{
        ui.setup();m=ui.m;
        ui.book("第一章 雨夜\n青石阶上落满了花。\n明月照山川。\n第二章 天明\n归去来兮。");
    }
    @After public void end(){ui.stop();}
    View panel(){
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        View view=m.panel.getWindow().getDecorView();
        view.measure(View.MeasureSpec.makeMeasureSpec(720,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(960,View.MeasureSpec.EXACTLY));
        view.layout(0,0,720,960);return view;
    }
    void click(String text){
        TextView target=ui.find(panel(),text);assertNotNull(text,target);target.performClick();
    }
    EditText field(View v,String hint){
        if(v instanceof EditText&&hint.contentEquals(((EditText)v).getHint()))return (EditText)v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){
                EditText e=field(g.getChildAt(i),hint);if(e!=null)return e;
            }
        }
        return null;
    }
    void set(String hint,String value){field(panel(),hint).setText(value);}
    void select(){
        m.selectText((TextView)m.list.getChildAt(1),8,20);
        TextView copy=ui.findStartingWith(panel(),"青石阶");
        assertNotNull(copy);
        Selection.setSelection((Spannable)copy.getText(),1,12);
    }
    @Test public void selectionHighlightAnnotationColorAndDelete()throws Exception{
        select();click("高亮");click("●");set("添加批注","夜景");click("保存");ui.draw();
        JSONObject item=m.notes.matching("highlight","夜景",true).get(0);
        assertEquals(ReaderNotes.INKS[1],item.getInt("color"));
        assertEquals("石阶上落满了花。\n明月",item.getString("quote"));
        Spanned text=(Spanned)((TextView)m.list.getChildAt(1)).getText();
        assertEquals(1,text.getSpans(1,2,BackgroundColorSpan.class).length);
        m.notes.show("highlight");click("编辑");set("添加批注","修订");click("保存");
        assertEquals(1,m.notes.matching("highlight","修订",true).size());
        click("删除");
        AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(m.notes.matching("highlight","",true).isEmpty());
        m.closePanel();ui.draw();
        assertFalse(m.records.hasHighlights(1));
    }
    @Test public void noteSearchOrderingAndMarkdown()throws Exception{
        select();click("笔记");set("写下想法","初读");set("标签，用空格分隔","月色 风景");click("保存");
        m.notes.show("note");click("新建");click("保存");
        assertNotNull(field(panel(),"写下想法").getError());
        set("写下想法","再读");click("保存");
        assertEquals("再读",m.notes.matching("note","",true).get(0).getString("body"));
        assertEquals("初读",m.notes.matching("note","",false).get(0).getString("body"));
        set("搜索正文、标签或章节","风景");click("编辑");set("写下想法","新想法");click("保存");
        assertEquals(1,m.notes.matching("note","新想法",true).size());
        StringWriter out=new StringWriter();
        ReaderNotes.markdown(out,"雨天",m.notes.matching("note","",true));
        assertTrue(out.toString().contains("> 石阶上落满了花。\n> 明月"));
        assertTrue(out.toString().contains("标签 · 月色 风景"));
        click("导出");Intent intent=Shadows.shadowOf(m).getNextStartedActivity();
        assertEquals(Intent.ACTION_CREATE_DOCUMENT,intent.getAction());
        assertEquals("text/markdown",intent.getType());
        android.net.Uri dest=android.net.Uri.parse("content://test/notes.md");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        Shadows.shadowOf(m.getContentResolver()).registerOutputStream(dest,bytes);
        m.onActivityResult(87,android.app.Activity.RESULT_OK,new Intent().setData(dest));
        Main.io.submit(()->{}).get(5,java.util.concurrent.TimeUnit.SECONDS);
        String exported=bytes.toString("UTF-8");
        assertTrue(exported,exported.contains("新想法"));
        assertTrue(exported.contains("标签 · 月色 风景"));
    }
    @Test public void bookmarkRenameRemarkReopenAndDelete()throws Exception{
        m.marks.toggle();m.marks.show();click("编辑");
        set("书签名称","回忆");set("书签备注","留待重读");click("保存");
        assertEquals("回忆",m.marks.find(0).getString("name"));
        m.closePanel();
        assertEquals("留待重读",new ReaderRecords(m).items.get(0).getString("body"));
        m.marks.show();click("删除");
        ShadowAlertDialog.getLatestAlertDialog().getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull(m.marks.find(0));assertFalse(m.marks.ribbon.marked);
    }
    @Test public void selectedTextCopyAndShare(){
        select();click("分享");
        Intent chooser=Shadows.shadowOf(m).getNextStartedActivity();
        Intent send=chooser.getParcelableExtra(Intent.EXTRA_INTENT);
        assertEquals(Intent.ACTION_SEND,send.getAction());
        click("复制");
        String copy=m.getSystemService(android.content.ClipboardManager.class).getPrimaryClip().getItemAt(0).getText().toString();
        assertEquals(copy,send.getStringExtra(Intent.EXTRA_TEXT));
        assertEquals("石阶上落满了花。\n明月",copy);
    }

    @Test public void selectionAcrossTrimmedCrLfUsesRawOffsets()throws Exception{
        m.book.close();
        ui.book("第一章 雨夜\r\n"+"秋".repeat(1532)+"\r\n明月照山川。\r\n");
        m.selectText((TextView)m.list.getChildAt(1),8,20);
        TextView copy=ui.findStartingWith(panel(),"秋");
        assertNotNull(copy);
        assertEquals(2,m.book.find(m.book.rows.get(1).start+1534));
        Selection.setSelection((Spannable)copy.getText(),1531,1536);
        click("高亮");click("保存");ui.draw();
        JSONObject item=m.notes.matching("highlight","",true).get(0);
        assertEquals("秋\r\n明月",item.getString("quote"));
        assertTrue(m.records.hasHighlights(1));assertTrue(m.records.hasHighlights(2));
    }
}
