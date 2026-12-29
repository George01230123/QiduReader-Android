package io.qidu;

import java.io.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class RepositoryTransferTest {
 @Test public void progressCountsActualBodyBytesIncludingSingleByteReads()throws Exception{
  List<Long> values=new ArrayList<>();byte[] input=new byte[20000];
  try(RepositoryTransfer transfer=new RepositoryTransfer(new ByteArrayInputStream(input),input.length,(bytes,total,elapsed)->{assertEquals(input.length,total);assertTrue(elapsed>=0);values.add(bytes);})){
   assertEquals(0,transfer.read());byte[] buffer=new byte[8192];while(transfer.read(buffer)!=-1){}
   assertEquals(input.length,transfer.received());
  }
  assertEquals(Long.valueOf(0),values.get(0));assertEquals(Long.valueOf(input.length),values.get(values.size()-1));
  assertTrue("Callbacks are throttled, not one per byte",values.size()<10);
 }
 @Test public void cancellationStopsEvenBufferedInputBeforeAnyPartialResult()throws Exception{
  Source.CallGroup group=new Source.CallGroup();Source.enterCallGroup(group);
  try(RepositoryTransfer transfer=new RepositoryTransfer(new ByteArrayInputStream(new byte[64]),-1,(b,t,e)->{})){
   assertEquals(0,transfer.read());group.cancel();assertThrows(InterruptedIOException.class,()->transfer.read(new byte[8]));
   assertEquals(1,transfer.received());
  }finally{Source.leaveCallGroup(group);}
 }
 @Test public void truncatedJsonReportsBytesButNeverYieldsImportPreview()throws Exception{
  byte[] bytes=("["+Demo.json+",{").getBytes(java.nio.charset.StandardCharsets.UTF_8);
  try(RepositoryTransfer transfer=new RepositoryTransfer(new ByteArrayInputStream(bytes),-1,(b,t,e)->{})){
   assertThrows(Source.Invalid.class,()->RuleStream.read(transfer));assertEquals(bytes.length,transfer.received());
  }
 }
}
