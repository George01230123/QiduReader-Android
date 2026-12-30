package io.qidu;
import android.content.Context;import org.json.*;import org.junit.*;import org.junit.runner.RunWith;import org.robolectric.*;import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class)
public class ImportEnabledStateTest {
 Library library;Context context;
 @Before public void open(){context=RuntimeEnvironment.getApplication();context.deleteDatabase("source_registry.db");context.getSharedPreferences("sources",0).edit().clear().commit();library=new Library(context);}
 @After public void close(){library.close();}
 @Test public void bulkUpdateKeepsExistingChoicesAndLeavesNewRulesDisabledUntilChosen()throws Exception{
  Source enabled=new Source(new JSONObject(Demo.json).put("bookSourceName","已启用"));Source disabled=new Source(new JSONObject(Demo.json).put("bookSourceName","已停用"));Source added=new Source(new JSONObject(Demo.json).put("bookSourceName","新增"));
  library.saveSource(enabled,true);library.saveSource(disabled,false);
  Source update=new Source(new JSONObject(disabled.raw).put("bookSourceGroup","更新分类"));
  library.importSources(java.util.Arrays.asList(enabled,update,added),false,"https://example.org/sources.json");
  assertTrue(library.sourceEntry(enabled.id).enabled);assertFalse(library.sourceEntry(disabled.id).enabled);assertFalse(library.sourceEntry(added.id).enabled);assertEquals(update.raw,library.sourceRaw(disabled.id));
 }
}
