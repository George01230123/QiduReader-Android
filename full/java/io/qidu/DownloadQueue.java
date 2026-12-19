package io.qidu;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A durable, user-started, single-worker chapter queue. */
final class DownloadQueue implements AutoCloseable {
    interface Downloader { void download(Library library,Library.DownloadTask task)throws Exception; }
    private final Library library;
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private final Downloader downloader;
    private volatile Runnable changed;
    private volatile Runnable stopped;
    private volatile Source.CallGroup activeCalls;
    private volatile boolean paused=true,closing,draining;

    DownloadQueue(Library library,Runnable onChanged){this(library,onChanged,DownloadQueue::downloadChapter);}
    DownloadQueue(Library library,Runnable onChanged,Downloader downloader){
        this.library=library;
        changed=onChanged;this.downloader=downloader;library.recoverDownloadTasks();
    }
    private static void downloadChapter(Library library,Library.DownloadTask task)throws Exception{
        Library.Catalog catalog=library.load(task.catalogId);
        int index=catalog.ids.indexOf(task.id);
        if(index<0)throw new Source.Invalid("目录已变更，找不到此章节");
        library.prepareForDownload(catalog,index,task.id);
    }
    synchronized void resume(){
        if(closing)return;
        library.resumePausedDownloads();paused=false;startWorker();notifyChanged();
    }
    synchronized void retryFailed(){
        if(closing)return;
        library.retryFailedDownloads();paused=false;startWorker();notifyChanged();
    }
    synchronized void pause(){
        if(closing)return;
        paused=true;library.pauseQueuedDownloads();notifyChanged();
    }
    private synchronized void startWorker(){
        if(closing||draining)return;
        draining=true;executor.execute(this::drain);
    }
    private void drain(){
        try{
            while(!closing&&!paused){
                Library.DownloadTask task=library.nextDownloadTask();
                if(task==null)break;
                notifyChanged();
                Source.CallGroup calls=new Source.CallGroup();activeCalls=calls;Source.enterCallGroup(calls);
                try{
                    try{
                        downloader.download(library,task);
                        if(library.cached(task.id))library.completeDownload(task.id);
                        else library.failDownload(task.id,"下载结束但章节缓存未生成");
                    }catch(Exception error){
                        if(closing||Thread.currentThread().isInterrupted()||"Canceled".equalsIgnoreCase(error.getMessage()))library.pauseDownload(task.id);
                        else library.failDownload(task.id,message(error));
                    }
                }finally{
                    Source.leaveCallGroup(calls);if(activeCalls==calls)activeCalls=null;
                }
                notifyChanged();
            }
        }finally{
            synchronized(this){
                draining=false;
                if(closing){library.pauseQueuedDownloads();notifyStopped();}
                else{
                    notifyChanged();
                    if(!paused&&library.hasQueuedDownloads())startWorker();
                }
            }
        }
    }
    static String message(Exception error){
        String value=error instanceof Source.Invalid?error.getMessage():error instanceof IOException?"网络请求失败，请检查连接后重试":error.getMessage();
        if(value==null||value.trim().isEmpty())value="章节下载失败";
        return value.substring(0,Math.min(240,value.length()));
    }
    private void notifyChanged(){Runnable callback=changed;if(callback!=null)callback.run();}
    synchronized boolean isIdle(){return !draining;}
    private void notifyStopped(){Runnable callback=stopped;stopped=null;if(callback!=null)callback.run();}
    @Override public void close(){close(null);}
    synchronized void close(Runnable onStopped){
        if(closing){if(onStopped!=null){if(draining)stopped=onStopped;else onStopped.run();}return;}
        closing=true;paused=true;changed=null;stopped=onStopped;library.pauseQueuedDownloads();executor.shutdown();
        if(draining){Source.CallGroup calls=activeCalls;if(calls!=null)calls.cancel();}else notifyStopped();
    }
}
