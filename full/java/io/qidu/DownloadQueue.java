// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.SSLException;
import static io.qidu.Library.*;

/** One dispatcher owns claims and cancellation. HTTP and chapter parsing run outside its lock. */
final class DownloadQueue implements AutoCloseable {
    interface Downloader { void download(Library library, DownloadTask task) throws Exception; }
    private static final int MAX_WORKERS=5;
    private static final long SAMPLE_MS=5000;
    private final ScheduledExecutorService dispatcher=Executors.newSingleThreadScheduledExecutor();
    private final ExecutorService workers=Executors.newFixedThreadPool(MAX_WORKERS);
    private final Library library;
    private final Downloader downloader;
    private final Map<String,Job> active=new HashMap<>();
    private final Map<String,Long> cooldown=new HashMap<>();
    private final ArrayDeque<Sample> samples=new ArrayDeque<>();
    private ScheduledFuture<?> wake;
    private String previous;
    private int limit;
    private boolean started,closing,online=true;
    private Runnable changed,stopped;

    private static final class Job {
        final DownloadTask task;
        final Source.CallGroup calls=new Source.CallGroup(true);
        boolean interrupted,discard,paused;
        Job(DownloadTask task){this.task=task;}
        void interrupt(){interrupted=true;calls.cancel();}
    }
    private static final class Sample {
        final String book;
        final long time,bytes;
        Sample(String book,long bytes){this.book=book;this.bytes=bytes;time=now();}
    }
    private static long now(){return TimeUnit.NANOSECONDS.toMillis(System.nanoTime());}

    DownloadQueue(Library library,Runnable changed){this(library,changed,null);}
    DownloadQueue(Library library,Runnable changed,Downloader downloader){
        this.library=library;this.changed=changed;this.downloader=downloader;
        limit=Math.max(1,Math.min(MAX_WORKERS,library.db.getInt("downloadConcurrency",3)));
        library.recoverDownloadTasks();
    }
    synchronized int limit(){return limit;}
    synchronized boolean online(){return online;}
    synchronized void setLimit(int count){
        if(closing)return;
        limit=Math.max(1,Math.min(MAX_WORKERS,count));
        library.db.edit().putInt("downloadConcurrency",limit).apply();
        schedule(0);
    }
    synchronized void network(boolean available){
        if(closing||online==available)return;
        online=available;
        if(!available)for(Job job:active.values())job.interrupt();
        schedule(0);
        notifyChanged();
    }
    synchronized void start(){
        if(closing)return;
        started=true;schedule(0);notifyChanged();
    }
    synchronized void resume(){resume(null);}
    synchronized void resume(String book){
        if(closing)return;
        if(book==null)library.resumePausedDownloads();
        else library.changeBook(book,DOWNLOAD_PAUSED,DOWNLOAD_QUEUED);
        for(Job job:active.values())if(book==null||book.equals(job.task.catalogId))job.paused=false;
        start();
    }
    synchronized void pause(){pause(null);}
    synchronized void pause(String book){
        if(closing)return;
        if(book==null){started=false;library.pauseQueuedDownloads();}
        else library.changeBook(book,DOWNLOAD_QUEUED,DOWNLOAD_PAUSED);
        for(Job job:active.values())if(book==null||book.equals(job.task.catalogId))job.paused=true;
        schedule(0);notifyChanged();
    }
    synchronized void retryFailed(){
        if(closing)return;
        library.retryFailedDownloads();start();
    }
    synchronized void retry(String id){
        if(closing)return;
        library.retryChapter(id);start();
    }
    synchronized void cancel(boolean includeCompleted){
        if(closing)return;
        started=false;
        library.cancelTasks(includeCompleted);
        for(Job job:active.values()){job.discard=true;job.interrupt();}
        samples.clear();schedule(0);notifyChanged();
    }
    private void schedule(long delay){
        if(wake!=null){wake.cancel(false);wake=null;}
        if(started&&!closing&&online&&active.size()<limit)
            wake=dispatcher.schedule(this::dispatch,delay,TimeUnit.MILLISECONDS);
    }
    private synchronized void dispatch(){
        wake=null;
        while(started&&!closing&&online&&active.size()<limit){
            long time=now();
            cooldown.values().removeIf(until->until<=time);
            Set<String> excluded=new HashSet<>(cooldown.keySet());
            Set<String> busy=new HashSet<>();
            for(Job job:active.values())if(!busy.add(job.task.host))excluded.add(job.task.host);
            DownloadTask task=library.claim(excluded,previous,active.keySet());
            if(task==null){
                if(!cooldown.isEmpty()&&library.hasQueuedDownloads())
                    schedule(Math.max(1,Collections.min(cooldown.values())-time));
                return;
            }
            previous=task.catalogId;
            // The built-in demo has no network I/O.
            if(!Source.DEMO.equals(task.host))cooldown.put(task.host,now()+350);
            Job job=new Job(task);
            active.put(task.id,job);
            workers.execute(()->run(job));notifyChanged();
        }
    }
    private void run(Job job){
        long bytes=0;
        Exception failure=null;
        Source.enterCallGroup(job.calls);
        try{
            if(downloader==null)bytes=library.downloadChapter(job.task);
            else downloader.download(library,job.task);
            if(!library.cached(job.task.id))throw new Source.Invalid("下载结束但章节缓存未生成");
        }catch(Exception error){failure=error;}
        finally{Source.leaveCallGroup(job.calls);}
        finish(job,bytes,failure);
    }
    private synchronized void finish(Job job,long bytes,Exception failure){
        DownloadTask task=job.task;
        active.remove(task.id);
        try{
            synchronized(library){
                if(job.discard||!library.downloadTaskActive(task.id))return;
                if(failure==null){
                    library.completeDownload(task.id);
                    if(bytes>0){trimSamples();samples.addLast(new Sample(task.catalogId,bytes));}
                }else if(failure instanceof Library.StorageFull){
                    library.failDownload(task.id,message(failure));
                    pause();
                }else if(job.interrupted||closing||!online){
                    library.setDownloadState(task.id,job.paused?DOWNLOAD_PAUSED:DOWNLOAD_QUEUED,"请求中断，等待恢复");
                }else{
                    boolean throttled=failure instanceof Source.Invalid&&message(failure).contains("HTTP 429");
                    if(throttled)cooldown.put(task.host,now()+30000);
                    if(task.attempts<3&&transientError(failure)){
                        long delay=task.attempts==1?1000:3000;
                        cooldown.merge(task.host,now()+delay,Math::max);
                        library.setDownloadState(task.id,job.paused?DOWNLOAD_PAUSED:DOWNLOAD_QUEUED,message(failure)+"，等待重试");
                    }else library.failDownload(task.id,message(failure));
                }
            }
        }finally{
            if(closing&&active.isEmpty())notifyStopped();
            else{schedule(0);notifyChanged();}
        }
    }
    static boolean transientError(Exception error){
        if(error instanceof Source.Invalid)
            return message(error).matches("(?s).*HTTP (408|429|5[0-9]{2}).*");
        return error instanceof IOException&&!(error instanceof SSLException)&&!(error instanceof Repository.Blocked);
    }
    static String message(Exception error){
        String value=error instanceof Source.Invalid?error.getMessage():
            error instanceof SSLException?"TLS 连接失败，请检查证书":
            error instanceof Repository.Blocked?"网站地址被公网安全策略拦截":
            error instanceof java.net.UnknownHostException?"域名解析失败":
            error instanceof java.net.SocketTimeoutException?"网络请求超时":
            error instanceof IOException?Repository.explain(error):error.getMessage();
        if(value==null||value.trim().isEmpty())value="章节下载失败";
        return value.substring(0,Math.min(240,value.length()));
    }
    private void trimSamples(){
        long threshold=now()-SAMPLE_MS;
        while(!samples.isEmpty()&&samples.peekFirst().time<threshold)samples.removeFirst();
    }
    /** Validated text bytes committed in the trailing five seconds, excluding cache hits. */
    synchronized long speed(String book){
        trimSamples();
        long bytes=0;
        for(Sample sample:samples)if(book==null||book.equals(sample.book))bytes+=sample.bytes;
        return bytes*1000/SAMPLE_MS;
    }
    private void notifyChanged(){if(changed!=null)changed.run();}
    synchronized boolean isIdle(){return active.isEmpty()&&wake==null;}
    private void notifyStopped(){Runnable callback=stopped;stopped=null;if(callback!=null)callback.run();}
    @Override public void close(){close(null);}
    synchronized void close(Runnable onStopped){
        if(onStopped!=null)stopped=onStopped;
        closing=true;changed=null;schedule(0);
        for(Job job:active.values())job.interrupt();
        dispatcher.shutdown();workers.shutdown();
        if(active.isEmpty())notifyStopped();
    }
}
