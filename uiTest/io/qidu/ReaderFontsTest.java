// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.graphics.Typeface;
import java.io.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ReaderFontsTest {
    ActivityController<? extends Main> controller;
    Main host;
    ReaderFonts fonts;

    @Before public void start() throws Exception{
        Class<? extends Main> type=Class.forName(BuildConfig.APPLICATION_ID.endsWith(".full")?"io.qidu.FullMain":"io.qidu.Main").asSubclass(Main.class);
        controller=Robolectric.buildActivity(type).setup();
        host=controller.get();
        fonts=new ReaderFonts(host);
    }
    @After public void stop(){controller.pause().stop().destroy();}

    @Test public void ttfPersistsAndFallsBackWhenDeleted()throws Exception{
        assertNotSame(Typeface.DEFAULT,fonts.face("zcool",400));
        String id;
        try(InputStream in=host.getResources().openRawResource(R.font.zcoolxiaowei)){
            id=fonts.install(in,"小薇.ttf");
        }
        try(InputStream in=host.getResources().openRawResource(R.font.zcoolxiaowei)){
            assertEquals(id,fonts.install(in,"小薇.ttf"));
        }
        ReaderFonts reopened=new ReaderFonts(host);
        assertEquals("小薇",reopened.name(id));
        assertNotSame(Typeface.DEFAULT,reopened.face(id,400));
        assertSame(reopened.face(id,400),reopened.face(id,400));
        assertEquals(700,reopened.face(id,700).getWeight());
        assertTrue(reopened.remove(id));
        assertSame(Typeface.DEFAULT,reopened.face(id,400));
        assertFalse(reopened.remove("zcool"));
        assertFalse(reopened.remove("../reader"));
    }

    @Test public void otfImportsAndInvalidInputLeavesItIntact()throws Exception{
        // Fixture is an original, two-glyph CFF OpenType font generated for these tests.
        String id;
        try(InputStream in=getClass().getResourceAsStream("/qidu-test.otf")){
            assertNotNull(in);
            id=fonts.install(in,"Test.OTF");
        }
        assertEquals("Test",fonts.name(id));
        Typeface before=fonts.face(id,400);
        assertNotSame(Typeface.DEFAULT,before);
        assertThrows(IOException.class,()->fonts.install(new ByteArrayInputStream(new byte[0]),"empty.ttf"));
        assertThrows(IOException.class,()->fonts.install(new ByteArrayInputStream(new byte[32]),"bad.otf"));
        byte[] cut=new byte[200];
        try(DataInputStream in=new DataInputStream(getClass().getResourceAsStream("/qidu-test.otf"))){
            in.readFully(cut);
        }
        assertThrows(IOException.class,()->fonts.install(new ByteArrayInputStream(cut),"cut.otf"));
        assertSame(before,fonts.face(id,400));
        assertSame(Typeface.DEFAULT,fonts.face("../../private",400));
        assertTrue(fonts.remove(id));
    }
}
