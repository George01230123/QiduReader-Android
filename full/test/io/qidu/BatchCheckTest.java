// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class BatchCheckTest {
    private static class Fake implements WebsiteAdapter {
        String name="蛊真人", chapter="第一章 纵身亡魔心仍不悔";
        String body="方源"+String.join("", Collections.nCopies(300,"字"));
        int calls;
        public Info info(){throw new AssertionError();}
        public BookInfo details(String url){throw new AssertionError();}
        public List<BookInfo> search(String title){
            calls++;
            return Collections.singletonList(new BookInfo("src","book",name,"","","","","book"));
        }
        public List<Chapter> catalog(String url){
            calls++;assertEquals("book",url);
            return Arrays.asList(new Chapter("序","preface"),new Chapter(chapter,"first"));
        }
        public String chapter(String title,String url){
            calls++;assertEquals("first",url);return body;
        }
    }
    private BatchCheck probe(Fake fake)throws Exception{
        BatchCheck result=new BatchCheck();
        result.check(fake,"蛊真人","纵身亡魔心仍不悔","方源");
        return result;
    }
    @Test public void exactBookChapterAndTextRequired()throws Exception{
        Fake fake=new Fake();
        BatchCheck result=probe(fake);
        assertEquals(BatchCheck.PASS,result.stage);
        assertFalse(result.detail.contains("方源"));
        assertEquals(3,fake.calls);
    }
    @Test public void unrelatedOrPartialTitleNeverOpensCatalog()throws Exception{
        for(String name:new String[]{"牧神记","蛊真人同人"}){
            Fake fake=new Fake();fake.name=name;
            assertEquals(1,probe(fake).stage);assertEquals(1,fake.calls);
        }
    }
    @Test public void noMatchingChapterDoesNotReadUnrelatedBody()throws Exception{
        Fake fake=new Fake();fake.chapter="第三章";
        assertEquals(3,probe(fake).stage);assertEquals(2,fake.calls);
    }
    @Test public void shortPaddedAndWrongBodyFail()throws Exception{
        Fake fake=new Fake();fake.body=fake.body.replace("方源","其他");
        assertEquals(5,probe(fake).stage);
        fake.body="方源"+String.join("",Collections.nCopies(310," "))+"示例文字长度不足无法通过";
        assertEquals(5,probe(fake).stage);
    }
    @Test public void networkAndContentFailuresKeepTheirStage(){
        for(int fail=0;fail<=4;fail+=2){
            final int step=fail;
            Fake fake=new Fake(){
                public List<BookInfo> search(String s){if(step==0)throw new IllegalStateException();return super.search(s);}
                public List<Chapter> catalog(String s){if(step==2)throw new IllegalStateException();return super.catalog(s);}
                public String chapter(String t,String u){return ""; }
            };
            BatchCheck result=new BatchCheck();
            try{result.check(fake,"蛊真人","第一章","");fail("failure expected");}
            catch(Exception expected){assertEquals(step,result.stage);}
        }
    }
    @Test public void largestUpdateIncludesDisabledAndExcludesOtherUpdates(){
        Library.SourceEntry a=new Library.SourceEntry("a","A","host","",false,42),
            b=new Library.SourceEntry("b","B","host","",true,42),
            c=new Library.SourceEntry("c","C","other","",true,44);
        assertEquals(Arrays.asList(a,b),BatchCheck.largestGroup(Arrays.asList(a,c,b)));
    }
}
