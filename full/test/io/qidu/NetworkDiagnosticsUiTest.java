// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.view.*;
import android.widget.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,qualifiers="w360dp-h720dp-port-xhdpi")
public class NetworkDiagnosticsUiTest {
    ActivityController<FullMain> controller;
    FullMain main;
    @Before public void open(){
        controller=Robolectric.buildActivity(FullMain.class).setup();main=controller.get();
    }
    @After public void close(){if(controller!=null)controller.pause().stop().destroy();}
    TextView find(View root,String text){
        if(root instanceof TextView&&text.contentEquals(((TextView)root).getText()))return (TextView)root;
        if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++){
            TextView hit=find(((ViewGroup)root).getChildAt(i),text);if(hit!=null)return hit;
        }
        return null;
    }
    EditText findEdit(View root){
        if(root instanceof EditText)return (EditText)root;
        if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++){
            EditText hit=findEdit(((ViewGroup)root).getChildAt(i));if(hit!=null)return hit;
        }
        return null;
    }
    @Test public void diagnosticToolIsAccessibleFromSourceManagement(){
        main.manage();
        TextView button=find(main.panel.getWindow().getDecorView(),"网络诊断");assertNotNull(button);button.performClick();
        EditText url=findEdit(main.panel.getWindow().getDecorView());assertNotNull(url);
        assertTrue(url.getText().toString().contains("cdn.jsdelivr.net"));
        for(String text:new String[]{"DNS 测试","IPv4 测试","IPv6 测试","TCP 测试","TLS 测试","TLS 1.2 测试","TLS 1.3 测试","HTTPS 测试","书源仓库测试","完整网络诊断"})
            assertNotNull(text,find(main.panel.getWindow().getDecorView(),text));
        main.closePanel();
    }
    @Test public void repositoryRowsShowPathAndSeparateCheckFromUpdate(){
        main.library.db.edit().putStringSet("sourceRepos",new java.util.HashSet<>(java.util.Arrays.asList(
            FullMain.TICKMAO_GITHUB_RAW,"https://raw.githubusercontent.com/other/repo/main/sources.json"))).commit();
        main.repositories();View root=main.panel.getWindow().getDecorView();
        assertNotNull(find(root,"/tickmao/Novel/master/sources/legado/full.json"));
        assertNotNull(find(root,"/other/repo/main/sources.json"));
        assertNotNull(find(root,"检查全部仓库（不导入）"));
        assertNull(find(root,"更新全部仓库"));
    }
    @Test public void bookInformationCanOpenWithoutFetchingNetwork()throws Exception{
        Library.Catalog c=new Library.Catalog("雨停以后","https://sample.qidu.invalid/book",
            new org.json.JSONArray().put(new org.json.JSONObject().put("name","第一章 雨停").put("url","https://sample.qidu.invalid/1")),"missing-source");
        c.metadata("","林海");main.catalog(c);
        TextView info=find(main.panel.getWindow().getDecorView(),"作品信息");assertNotNull(info);info.performClick();
        View root=main.panel.getWindow().getDecorView();
        assertNotNull(find(root,"作者：林海"));
        assertNotNull(find(root,"尚未获取简介，可刷新作品信息。"));
        assertNotNull(find(root,"刷新作品信息"));
        assertNotNull(find(root,"返回目录"));
    }
    @Test public void failedChapterOffersRetryAndKeepsCurrentReadingContext()throws Exception{
        Library.Catalog c=new Library.Catalog("雨停以后","https://sample.qidu.invalid/book",
            new org.json.JSONArray().put(new org.json.JSONObject().put("name","第一章 雨停").put("url","https://sample.qidu.invalid/1")),"missing-source");
        main.currentBook=c;main.read(c,0);main.task.get(10,java.util.concurrent.TimeUnit.SECONDS);
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        android.app.AlertDialog dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);assertEquals("重试本章",dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).getText().toString());
        assertEquals("返回目录",dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).getText().toString());
        assertSame(c,main.currentBook);
    }
    @Test public void savedRepositoryFailureIsClearlyAHistoricalNetworkResult(){
        String url="https://cdn.jsdelivr.net/gh/tickmao/Novel@master/sources/legado/full.json";
        main.repositoryStatus(url,"失败","DNS 地址 198.18.0.97 被拦截");
        String status=main.repositoryStatus(url);
        assertTrue(status,status.contains("上次检测"));
        assertTrue(status,status.contains("请求网络"));
        assertTrue(status,status.contains("198.18.0.97"));
    }
}
