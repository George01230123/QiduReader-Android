package io.qidu;

import java.io.*;

/** Count streamed bytes without retaining the repository; never expose URLs or rule content. */
final class RepositoryTransfer extends FilterInputStream {
 interface Progress {void update(long bytes,long total,long elapsedMillis);}
 private final Progress progress;
 private final long total,started=System.nanoTime();
 private long received,lastReport;
 private boolean finished;
 RepositoryTransfer(InputStream input,long total,Progress progress){
  super(input);this.total=total;this.progress=progress==null?(b,t,e)->{}:progress;report(true);
 }
 long received(){return received;}
 long elapsedMillis(){return Math.max(0,(System.nanoTime()-started)/1000000);}
 private void report(boolean force){
  long now=System.nanoTime();if(force||now-lastReport>=500000000L){lastReport=now;progress.update(received,total,elapsedMillis());}
 }
 private int counted(int n)throws IOException{
  if(n>0){received+=n;report(false);}else if(n<0){finished=true;report(true);}
  NetworkTransport.checkCancelled();return n;
 }
 @Override public int read()throws IOException{
  NetworkTransport.checkCancelled();int b=in.read();counted(b<0?-1:1);return b;
 }
 @Override public int read(byte[] b,int off,int len)throws IOException{
  NetworkTransport.checkCancelled();return counted(in.read(b,off,len));
 }
 @Override public void close()throws IOException{
  try{super.close();}finally{if(!finished){finished=true;report(true);}}
 }
}
