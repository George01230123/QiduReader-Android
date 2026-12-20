// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.widget.LinearLayout;
import java.io.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ReaderThemesTest {
    @Test public void themesRoundTripAndKeepTypography()throws Exception{
        ReaderStyle s=new ReaderStyle();s.paper=0xffcccccc;s.title=0xff181913;
        s.selection=0xfffefefe;s.highlight=0xff215c18;s.ink=0xff231a17;
        s.overlay=56;s.size=38;s.background="../../private-data";
        String geometry=s.geometry();
        for(String id:ReaderThemes.IDS){
            s.theme=id;
            int[] palette=ReaderThemes.palette(s,id);
            assertNotEquals(palette[0],palette[1]);
            assertNotEquals(palette[3],palette[4]);
            JSONObject json=ReaderThemes.encode(s);
            assertFalse(json.has("font"));assertFalse(json.has("size"));assertFalse(json.has("background"));
            ReaderStyle result=ReaderThemes.parse(new JSONObject(json.toString()));
            assertEquals(s.overlay,result.overlay);
            assertArrayEquals(palette,ReaderThemes.palette(result,result.theme));
            assertEquals(geometry,s.geometry());
        }
    }
    @Test public void rejectCorruptOrInvisibleTheme()throws Exception{
        JSONObject object=ReaderThemes.encode(new ReaderStyle());
        assertThrows(Exception.class,()->ReaderThemes.parse(object.put("overlay",101)));
        assertThrows(Exception.class,()->ReaderThemes.parse(object.put("overlay",50).put("paper","magenta")));
        assertThrows(Exception.class,()->ReaderThemes.parse(object.put("paper",object.getString("ink"))));
        assertThrows(Exception.class,()->ReaderThemes.parse(new JSONObject()));
        assertThrows(IOException.class,()->ReaderThemes.decode(new byte[]{1,2,3,4}));
    }
    @Test public void systemAndHourBoundaries(){
        ReaderStyle s=new ReaderStyle();s.theme="green";
        assertEquals("green",ReaderThemes.resolve(s,true,0));
        s.auto="system";
        assertEquals("night",ReaderThemes.resolve(s,true,12));
        assertEquals("green",ReaderThemes.resolve(s,false,2));
        s.auto="time";
        assertEquals("green",ReaderThemes.resolve(s,true,7));
        assertEquals("night",ReaderThemes.resolve(s,false,19));
        assertEquals("night",ReaderThemes.resolve(s,false,6));
        s.dayHour=17;s.nightHour=5;
        assertEquals("night",ReaderThemes.resolve(s,false,9));
        assertEquals("green",ReaderThemes.resolve(s,false,1));
        assertEquals("green",ReaderThemes.resolve(s,false,23));
    }
    @Test public void largeImageSampledBeforeDisplay()throws Exception{
        Bitmap src=Bitmap.createBitmap(3200,1100,Bitmap.Config.RGB_565);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        assertTrue(src.compress(Bitmap.CompressFormat.PNG,100,bytes));src.recycle();
        Bitmap sampled=ReaderThemes.decode(bytes.toByteArray());
        assertTrue(sampled.getWidth()<=2048);
        assertTrue(sampled.getWidth()*sampled.getHeight()<=2500000);
        sampled.recycle();
    }
    @Test public void switchAllThemesInPlaceAndRejectUntrustedFileNames()throws Exception{
        Class<? extends Main> type=Class.forName(BuildConfig.APPLICATION_ID.endsWith(".full")?
            "io.qidu.FullMain":"io.qidu.Main").asSubclass(Main.class);
        ActivityController<? extends Main> controller=Robolectric.buildActivity(type).setup();
        try{
            Main activity=controller.get();
            ReaderThemes manager=activity.themes;
            LinearLayout panel=activity.box(false);
            ReaderStyle style=new ReaderStyle();
            AtomicInteger changes=new AtomicInteger();
            manager.controls(panel,style,changes::incrementAndGet);
            for(int i=0;i<8;i++){
                LinearLayout row=(LinearLayout)((LinearLayout)panel.getChildAt(0)).getChildAt(i/4);
                assertTrue(row.getChildAt(i%4).performClick());
                assertEquals(ReaderThemes.IDS[i],style.theme);
                View target=new View(activity);
                style.background="../../unsafe.jpg";
                manager.apply(target,style);
                assertEquals(manager.colors(style)[0],((ColorDrawable)target.getBackground()).getColor());
            }
            assertEquals(8,changes.get());
            style.auto="time";manager.watch(style,changes::incrementAndGet);
            manager.watch(null,null);
        }finally{controller.pause().stop().destroy();}
    }
    @Test public void systemDocumentRoundTripIncludesSampledBackground()throws Exception{
        Class<? extends Main> type=Class.forName(BuildConfig.APPLICATION_ID.endsWith(".full")?
            "io.qidu.FullMain":"io.qidu.Main").asSubclass(Main.class);
        ActivityController<? extends Main> controller=Robolectric.buildActivity(type).setup();
        try{
            Main host=controller.get();
            ReaderStyle s=new ReaderStyle();s.theme="green";s.size=38;
            ReaderThemes manager=host.themes;
            android.net.Uri uri=android.net.Uri.parse("content://theme.test/doc");
            android.content.Intent data=new android.content.Intent().setData(uri);
            org.robolectric.shadows.ShadowContentResolver resolver=Shadows.shadowOf(host.getContentResolver());
            Bitmap source=Bitmap.createBitmap(320,180,Bitmap.Config.ARGB_8888);source.eraseColor(Color.BLUE);
            ByteArrayOutputStream image=new ByteArrayOutputStream();
            assertTrue(source.compress(Bitmap.CompressFormat.PNG,100,image));source.recycle();
            resolver.registerInputStream(uri,new ByteArrayInputStream(image.toByteArray()));
            AtomicInteger changes=new AtomicInteger();
            manager.pick(ReaderThemes.PHOTO,s,changes::incrementAndGet);
            manager.result(ReaderThemes.PHOTO,android.app.Activity.RESULT_OK,data);
            await(()->changes.get()==1);
            assertEquals("custom",s.theme);
            assertTrue(new File(host.getFilesDir(),"backgrounds/"+s.background).isFile());
            int bg=s.paper;
            ByteArrayOutputStream exported=new ByteArrayOutputStream();
            resolver.registerOutputStream(uri,exported);
            manager.pick(ReaderThemes.EXPORT,s,changes::incrementAndGet);
            manager.result(ReaderThemes.EXPORT,android.app.Activity.RESULT_OK,data);
            await(()->exported.size()>10);
            assertTrue(new JSONObject(exported.toString("UTF-8")).has("image"));
            s.theme="white";s.background="";s.size=29;
            resolver.registerInputStream(uri,new ByteArrayInputStream(exported.toByteArray()));
            manager.pick(ReaderThemes.IMPORT,s,changes::incrementAndGet);
            manager.result(ReaderThemes.IMPORT,android.app.Activity.RESULT_OK,data);
            await(()->changes.get()==2);
            assertEquals(bg,s.paper);assertEquals("custom",s.theme);assertEquals(29,s.size);
            assertTrue(new File(host.getFilesDir(),"backgrounds/"+s.background).isFile());
            View target=new View(host);
            manager.apply(target,s);
            await(()->target.getBackground() instanceof android.graphics.drawable.LayerDrawable);
            target.getBackground().setBounds(0,0,200,340);
            assertEquals(0,target.getBackground().getMinimumHeight());
        }finally{controller.pause().stop().destroy();}
    }
    static void await(java.util.function.BooleanSupplier predicate)throws Exception{
        long end=System.nanoTime()+3_000_000_000L;
        while(!predicate.getAsBoolean()&&System.nanoTime()<end){
            Thread.sleep(10);
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        }
        assertTrue(predicate.getAsBoolean());
    }
}
