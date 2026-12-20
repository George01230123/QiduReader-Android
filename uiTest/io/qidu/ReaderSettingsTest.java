package io.qidu;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class ReaderSettingsTest {
    @Test public void desktopFieldMappingKeepsLogicalUnits(){
        ReaderStyle s=ReaderStyle.decode("{\"fontSize\":21,\"lineHeight\":1.9,\"width\":760,\"font\":\"serif\",\"theme\":\"dark\"}");
        assertEquals(21,s.size);assertEquals(190,s.line);assertEquals("night",s.theme);
        assertEquals(100,s.width);assertEquals("serif",s.font);
    }
    @Test public void migrationAndOverrides(){
        android.content.SharedPreferences p=RuntimeEnvironment.getApplication().getSharedPreferences("migration",0);
        p.edit().clear().putInt("size",25).putInt("line",185).putBoolean("night",true).putInt("bookpos",117).commit();
        ReaderSettings store=new ReaderSettings(p);
        ReaderStyle s=store.load("book");
        assertEquals(25,s.size);assertEquals(27,s.titleSize);assertEquals("night",s.theme);
        store.independent("book",true,s);s.size=31;s.indent=3;s.font="serif";
        store.save("book",s);store.saveProfile("夜读",s);
        store=new ReaderSettings(p);
        assertEquals(s.geometry(),store.load("book").geometry());
        assertEquals(25,store.load("other").size);
        assertEquals(31,store.profile("夜读").size);
        store.independent("book",false,s);assertEquals(25,store.load("book").size);
        store.deleteProfile("夜读");assertTrue(store.profiles().isEmpty());
        assertEquals(117,p.getInt("bookpos",0));
        assertEquals(19,ReaderStyle.decode("bad json").size);
    }
}
