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
        for(String text:new String[]{"DNS 测试","IPv4 测试","IPv6 测试","TCP 测试","TLS 测试","HTTPS 测试","书源仓库测试","完整网络诊断"})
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
}
