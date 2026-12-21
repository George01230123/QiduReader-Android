// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
public class PersonalLibraryTest {
    ActivityController<Main> controller;
    Main main;
    PersonalLibrary library;
    @Before public void setup()throws Exception{
        controller=Robolectric.buildActivity(Main.class).setup();
        main=controller.get();library=new PersonalLibrary(main);
    }
    @After public void stop(){if(library!=null)library.close();if(controller!=null)controller.pause().stop().destroy();}
    @Test public void localMigrationPreservesStableIdAndProgress()throws Exception{
        File root=new File(main.getFilesDir(),"books");File dir=new File(root,"a".repeat(64));assertTrue(dir.mkdirs());
        Files.write(new File(dir,"index").toPath(),"ok".getBytes(StandardCharsets.UTF_8));
        main.prefs.edit().putString(dir.getName()+"name","中文书名").putString(dir.getName()+"format","TXT")
            .putInt(dir.getName()+"pos",50).putLong(dir.getName()+"time",1234).apply();
        library.syncLocal(root,main.prefs);
        PersonalLibrary.Entry e=library.query(new PersonalLibrary.Query()).get(0);
        assertEquals(dir.getName(),e.id);assertEquals("中文书名",e.title);assertEquals("TXT",e.format);
        assertEquals(50,e.progress);
    }
    @Test public void metadataTagsFiltersAndSortingUseSqlite(){
        library.registerLocal("local-a","A书","TXT",null,10);
        library.registerOnline("online-b","B书","作者乙","","简介","source","https://example.invalid",20,0,20);
        library.registerOnline("online-c","C书","作者丙","","简介","source","https://example.invalid",20,10,30);
        library.addTag("收藏");library.setTag("online-c","收藏",true);
        library.updateProgress("online-c",5000,40);library.setFavorite("online-c",true);
        PersonalLibrary.Query q=new PersonalLibrary.Query();q.tags=Collections.singletonList("收藏");q.reading="reading";q.download="downloaded";
        List<PersonalLibrary.Entry> rows=library.query(q);assertEquals(1,rows.size());assertEquals("online-c",rows.get(0).id);
        q.tags=Collections.emptyList();q.reading="all";q.download="all";q.sort="title";assertEquals("local-a",library.query(q).get(0).id);
        library.replaceTags("local-a",Arrays.asList("收藏","待读"));
        q.tags=Collections.singletonList("待读");assertEquals(1,library.query(q).size());assertEquals("local-a",library.query(q).get(0).id);
    }
    @Test public void removeBookDoesNotTouchOtherRows(){
        library.registerLocal("a","A","TXT",null,1);library.registerLocal("b","B","TXT",null,2);
        library.addCategory("玄幻");library.setCategory("a","玄幻",true);library.remove("a");
        PersonalLibrary.Query q=new PersonalLibrary.Query();assertEquals(1,library.count(q));assertEquals("b",library.query(q).get(0).id);
    }
    TextView find(View view,String text){
        if(view instanceof TextView&&text.contentEquals(((TextView)view).getText()))return (TextView)view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){TextView x=find(((ViewGroup)view).getChildAt(i),text);if(x!=null)return x;}
        return null;
    }
    @Test public void unifiedLibraryPanelSupportsSearchAndGrid(){
        main.personal.registerLocal("ui-a","图书 A","TXT",null,1);
        main.openLibrary();
        View panel=main.panel.getWindow().getDecorView();
        assertNotNull(find(panel,"个人书库"));

        TextView toggle=find(panel,"网格");assertNotNull(toggle);toggle.performClick();
        assertNotNull(main.panel.getWindow().getDecorView());
        main.closePanel();
    }

}
