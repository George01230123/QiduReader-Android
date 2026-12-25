package io.qidu;

import android.content.Context;
import java.io.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=34)
public class SourceRegistryTest {
    Context context;
    @Before public void reset(){context=RuntimeEnvironment.getApplication();new File(context.getFilesDir(),"source-adapter-metadata.v1.json").delete();new File(context.getFilesDir(),"source-adapter-metadata.v1.json.bak").delete();}
    @Test public void provenanceIsRedactedAndHistoryDeduplicatesUnchangedRules()throws Exception{
        Source source=new Source(new JSONObject(Demo.json));SourceRegistry registry=new SourceRegistry(context);
        registry.remember(source,"https://user:password@example.org/list?token=secret#private",100);
        registry.remember(source,"https://example.org/list?token=other",200);
        JSONObject entry=registry.entry(source.id);
        assertEquals(1,entry.getJSONArray("history").length());assertEquals("untested",entry.getString("status"));
        assertFalse(registry.exportJson().contains("secret"));assertFalse(registry.exportJson().contains("password"));
        assertFalse(registry.exportJson().contains("ruleContent"));
    }
    @Test public void ruleChangesResetVerificationAndKeepBoundedVersions()throws Exception{
        SourceRegistry registry=new SourceRegistry(context);Source first=new Source(new JSONObject(Demo.json));
        registry.remember(first,"",1);registry.checked(first.id,SourceRegistry.VERIFIED,"",2);
        for(int i=0;i<6;i++)registry.remember(new Source(new JSONObject(Demo.json).put("bookSourceGroup","version"+i)),"",3+i);
        JSONObject entry=new SourceRegistry(context).entry(first.id);
        assertEquals("untested",entry.getString("status"));assertEquals(3,entry.getJSONArray("history").length());
    }
    @Test public void invalidImportCannotErasePreviouslyStoredMetadata()throws Exception{
        SourceRegistry registry=new SourceRegistry(context);Source source=new Source(new JSONObject(Demo.json));registry.remember(source,"",1);
        registry.customize(source.id,7,"轻小说");String original=registry.exportJson();
        assertThrows(IOException.class,()->registry.importJson("{\"version\":1,\"entries\":[{\"id\":\"x\"}]}"));
        assertEquals(original,new SourceRegistry(context).exportJson());
        assertThrows(IOException.class,()->registry.checked(source.id,"success_from_unknown_tool","",3));
    }
    @Test public void exportsRoundtripWithoutImportingVerificationClaims()throws Exception{
        SourceRegistry registry=new SourceRegistry(context);Source source=new Source(new JSONObject(Demo.json));registry.remember(source,"",1);
        registry.customize(source.id,9,"玄幻奇幻");registry.checked(source.id,SourceRegistry.VERIFIED,"",2);String backup=registry.exportJson();
        reset();SourceRegistry restored=new SourceRegistry(context);restored.importJson(backup);
        assertEquals(9,restored.entry(source.id).getInt("priority"));assertEquals("玄幻奇幻",restored.entry(source.id).getString("category"));
        assertEquals("untested",restored.entry(source.id).getString("status"));
    }
    @Test public void importedHistoryRedactsUntrustedQueryParameters()throws Exception{
        SourceRegistry registry=new SourceRegistry(context);Source source=new Source(new JSONObject(Demo.json));registry.remember(source,"",1);
        JSONObject backup=new JSONObject(registry.exportJson());JSONObject version=new JSONObject().put("digest",new JSONObject(backup.getJSONObject("entries").getJSONObject(source.id).getJSONArray("history").get(0).toString()).getString("digest"))
            .put("recordedAt",2).put("origin","https://example.org/book?token=private");
        backup.getJSONObject("entries").getJSONObject(source.id).put("history",new JSONArray().put(version));
        registry.importJson(backup.toString());assertFalse(registry.exportJson().contains("private"));
    }
}
