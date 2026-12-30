// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.io.File;
import java.util.Arrays;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class LocalReadingTest {
    @Test public void showsOnlySavedChaptersInCatalogOrderEvenWithoutSource()throws Exception{
        Library library=new Library(RuntimeEnvironment.getApplication());
        try{
            Library.Catalog c=DownloadQueueTest.catalog(6);
            assertTrue(LocalReading.available(library,c).isEmpty());
            for(int i:new int[]{4,1}){
                library.saveChapter(c,i,null,"本地章节测试，正文足够长用于验证离线书架和章节目录。"+i,c.sourceId,false);
            }
            assertEquals(Arrays.asList(1,4),LocalReading.available(library,c));
            assertTrue(new File(library.root,c.ids.get(1)+"/text").delete());
            assertEquals(Arrays.asList(4),LocalReading.available(library,c));
        }finally{library.close();}
    }
}
