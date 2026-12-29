// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;

public class RuleStreamTest {
    private static RuleStream.Result parse(String json) throws Exception {
        return RuleStream.read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }
    @Test public void diagnosticsParsesJsonOnlyAfterSuccessfulDownload() throws Exception {
        String result=NetworkDiagnostics.parseJson(Demo.json);
        assertTrue(result.contains("1 条"));
        assertThrows(Source.Invalid.class,()->NetworkDiagnostics.parseJson("<html>reset</html>"));
    }
    @Test public void acceptsSingleSourceWithBomAndEscapedPunctuation() throws Exception {
        String json=Demo.json.replaceFirst("\\{", "{ \"metadata\": [true,false,null,-2.3e+4],");
        assertEquals(1,parse("\ufeff \n"+json).good.size());
        RuleStream.Result result=parse("[{\"note\":\"\\\"}][\\\\\"},"+Demo.json+","+Demo.json+"]");
        assertEquals(3,result.total);
        assertEquals(1,result.good.size());
        assertEquals(Source.DEMO,result.good.values().iterator().next().host);
    }
    @Test public void skipsHugeUnsupportedEntriesAndContinuesBeyondTwoMiB() throws Exception {
        String large="{\"note\":\""+"x".repeat(1100000)+"\"}";
        RuleStream.Result result=parse("["+large+","+large+","+Demo.json+"]");
        assertEquals(3,result.total);
        assertEquals(1,result.good.size());
        assertTrue(result.reason.contains("过大"));
    }
    @Test public void refusesHtmlAndUnsupportedRulesWithDifferentMessages() {
        assertTrue(assertThrows(Source.Invalid.class,()->parse(" \n<html>")).getMessage().contains("网页"));
        assertTrue(assertThrows(Source.Invalid.class,()->parse("[{}]")).getMessage().contains("书源"));
    }
    @Test public void invalidTailCannotYieldPartialImport() {
        for(String tail:new String[]{",]","] true",",{]","",",{'key':false}]",",{\"s\":01}]",",{\"s\":\"\\q\"}]",",{\"a\":false,}]",",{\"a\":\"\n\"}]"}){
            assertThrows(tail,Source.Invalid.class,()->parse("["+Demo.json+tail));
        }
        assertThrows(Source.Invalid.class,()->parse("["+Demo.json+",{\"a\":"+"[".repeat(19)+"0"+"]".repeat(19)+"}]"));
        assertThrows(Source.Invalid.class,()->parse("["+"{},".repeat(20000)+Demo.json+"]"));
    }
    @Test public void rejectsInvalidUtf8AndPreservesNetworkErrors() {
        assertThrows(Source.Invalid.class,()->RuleStream.read(new ByteArrayInputStream(new byte[]{'[','"',(byte)0xff,'"',']'})));
        IOException error=new IOException("disconnected");
        assertSame(error,assertThrows(IOException.class,()->RuleStream.read(new InputStream(){
            public int read() throws IOException {throw error;}
        })));
    }
    @Test public void boundsDecodedBytesEvenForUnendingWhitespace() {
        InputStream endless=new InputStream(){
            public int read(){return ' ';}
            public int read(byte[] b,int off,int len){
                java.util.Arrays.fill(b,off,off+len,(byte)' ');
                return len;
            }
        };
        assertTrue(assertThrows(Source.Invalid.class,()->RuleStream.read(endless)).getMessage().contains("64 MiB"));
    }
    @Test public void streamsRepositoryAboveOld32MiBLimitWithoutRetainingPadding()throws Exception {
        InputStream padding=new InputStream(){
            int left=38*1024*1024;
            public int read(){if(left==0)return -1;left--;return ' ';}
            public int read(byte[] b,int off,int len){if(left==0)return -1;int n=Math.min(left,len);java.util.Arrays.fill(b,off,off+n,(byte)' ');left-=n;return n;}
        };
        RuleStream.Result result=RuleStream.read(new SequenceInputStream(new ByteArrayInputStream(Demo.json.getBytes(StandardCharsets.UTF_8)),padding));
        assertEquals(1,result.total);assertEquals(1,result.good.size());
    }
}
