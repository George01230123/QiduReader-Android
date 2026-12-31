// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.app.*;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.os.*;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;
import okhttp3.*;

/** A sheet-scoped view over durable chapter tasks. No polling survives dismissal. */
final class DownloadPanel {
    private final FullMain screen;
    private final Library library;
    private final DownloadQueue queue;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Map<String,Integer> sizes=new HashMap<>();
    private final Map<String,Sample> samples=new HashMap<>();
    private final ArrayList<Object> items=new ArrayList<>();
    private Dialog dialog;
    private TextView summary,storage,limit;
    private ProgressBar total;
    private ListView list;
    private String expanded;
    private int page;
    private boolean onlyFailures,fetchCovers;
    private final Map<String,String> urls=new HashMap<>(); // worker only
    private final ExecutorService images=Executors.newSingleThreadExecutor();
    private final Set<String> requested=new HashSet<>();
    private final Source.CallGroup calls=new Source.CallGroup();
    private static final LruCache<String,Bitmap> covers=new LruCache<>(16);
    private static final int PAGE=60;

    private int request;

    DownloadPanel(FullMain screen){
        this.screen=screen;
        library=screen.library;
        queue=screen.downloadQueue;
    }

    static final class Group {
        String id,title,current,error,url="",eta="";
        int count,done,waiting,paused,failed,running,chapters;
        long speed;
        String status(){
            if(running>0)return "↓ 正在下载";
            if(waiting>0)return "◷ 等待中";
            if(paused>0)return "Ⅱ 已暂停";
            if(failed>0)return done>0?"! 部分完成":"! 下载失败";
            return count>0&&done==count?"✓ 任务完成":"等待中";
        }
        void include(Group g){
            count+=g.count;done+=g.done;waiting+=g.waiting;
            running+=g.running;paused+=g.paused;failed+=g.failed;
        }
        String counts(){
            return "已完成 "+done+"/"+count+" · 待下载 "+waiting+" · 暂停 "+paused+" · 失败 "+failed;
        }
    }

    /** ETA uses observed chapter throughput, never a fabricated byte total. */
    static final class Sample {
        int finished=-1;
        long start;
        String estimate(Group g,long now){
            if(g.running+g.waiting==0){finished=-1;return "";}
            if(finished<0||g.done<finished){finished=g.done;start=now;}
            if(g.done==finished||now-start<1000)return "估算中";
            long seconds=Math.max(1,(now-start)*(g.running+g.waiting)/(g.done-finished)/1000);
            return "约 "+(seconds<60?seconds+" 秒":seconds<3600?(seconds+59)/60+" 分钟":seconds/3600+" 小时 "+seconds%3600/60+" 分钟");
        }
    }

    private ProgressBar bar(){
        ProgressBar v=new ProgressBar(screen,null,android.R.attr.progressBarStyleHorizontal);
        v.setProgressTintList(ColorStateList.valueOf(screen.accent));
        return v;
    }
    private TextView action(String name,Runnable run){
        TextView button=screen.action(name,run);
        button.setTextSize(14);button.setPadding(screen.dp(4),0,screen.dp(4),0);
        return button;
    }
    void show(){
        LinearLayout sheet=screen.sheet("下载管理");
        summary=screen.label("正在读取任务…",14,screen.ink);sheet.addView(summary);
        total=bar();sheet.addView(total,-1,screen.dp(10));
        storage=screen.label("",12,screen.muted);sheet.addView(storage);
        LinearLayout row=screen.box(true);sheet.addView(row);
        screen.weight(row,action("继续全部",()->change(queue::resume)));
        screen.weight(row,action("暂停全部",()->change(queue::pause)));
        screen.weight(row,action("重试失败",()->change(queue::retryFailed)));
        screen.weight(row,action("更多",this::more));
        limit=action("",this::presets);
        screen.round(limit,screen.card,12);sheet.addView(limit,-1,-2);
        limit.setText("并发上限 "+queue.limit()+" 章 · 调整下载速度");
        list=new ScrollGrip.Rows(screen);list.setDivider(null);list.setDividerHeight(screen.dp(8));
        list.setAdapter(adapter);list.setPadding(0,screen.dp(10),0,screen.dp(8));
        sheet.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        screen.showSheet(sheet,-1);dialog=screen.panel;
        dialog.setOnDismissListener(d->{
            if(screen.panel==d)screen.panel=null;
            request++;ui.removeCallbacksAndMessages(null);calls.cancel();images.shutdownNow();
        });
        refresh();
    }

    private void presets(){
        new AlertDialog.Builder(screen).setTitle("同时下载的章节数")
            .setSingleChoiceItems(new String[]{"保守 · 1 章","2 章","均衡 · 3 章","4 章","高速 · 5 章"},queue.limit()-1,
                (d,i)->{d.dismiss();change(()->queue.setLimit(i+1));})
            .setNegativeButton("取消",null).show();
    }
    private void more(){
        String[] options={"取消全部未完成任务","删除已完成任务","清空下载队列"};
        new AlertDialog.Builder(screen).setTitle("批量管理").setItems(options,(d,i)->
            confirm(options[i],"只移除所选任务记录，已保存的章节和阅读进度将保留。",()->{
                if(i==1)library.clearCompletedDownloads();else queue.cancel(i==2);
            })).show();
    }
    private void confirm(String title,String text,Runnable run){
        new AlertDialog.Builder(screen).setTitle(title+"？").setMessage(text).setNegativeButton("返回",null)
            .setPositiveButton("确认",(d,i)->change(run)).show();
    }

    private boolean showing(){return screen.panel==dialog&&dialog.isShowing()&&!screen.isDestroyed();}
    private void change(Runnable operation){
        screen.worker.execute(()->{
            try{operation.run();}
            catch(Exception e){ui.post(()->{if(showing())screen.fail(e);});}
            ui.post(this::refresh);
        });
    }

    private final Runnable tick=this::refresh;
    private void refresh(){
        if(!showing())return;
        ui.removeCallbacks(tick);
        int token=++request,index=page;String selected=expanded;boolean failed=onlyFailures;
        screen.worker.execute(()->{
            try{
                Group all=new Group();ArrayList<Object> rows=new ArrayList<>();
                read(all,rows,selected,index,failed);
                boolean online=queue.online();int concurrent=queue.limit();
                long used=library.usage(),free=library.root.getUsableSpace();
                ui.post(()->{
                    if(!showing()||request!=token)return;
                    fetchCovers=online&&all.running+all.waiting==0;
                    summary.setText(all.count==0?"还没有任务，可从目录一键下载。":all.counts()+"\n"+(!online&&all.waiting>0?"等待联网":"下载中 "+all.running)+" · 剩余 "+(all.count-all.done)+" · "+rate(all));
                    total.setMax(Math.max(1,all.count));total.setProgress(all.done,true);
                    storage.setText("在线缓存 "+size(used)+" · 可用空间 "+size(free));
                    limit.setText("并发上限 "+concurrent+" 章 · 调整下载速度");
                    items.clear();items.addAll(rows);adapter.notifyDataSetChanged();
                    ui.postDelayed(tick,all.running+all.waiting>0?900:3000);
                });
            }catch(Exception e){
                ui.post(()->{if(showing()&&request==token)summary.setText("无法读取下载任务，请重新打开下载管理。");});
            }
        });
    }
    private String size(long n){return Formatter.formatShortFileSize(screen,n);}
    private String rate(Group g){return size(g.running+g.waiting==0?0:g.speed)+"/s"+(g.eta.isEmpty()?"":" · "+g.eta);}

    private void read(Group all,List<Object> rows,String selected,int index,boolean failed){
        List<Group> groups=new ArrayList<>();
        // Aggregate directly in SQLite. Materialize at most one page of chapters.
        synchronized(library){
            try(Cursor c=library.sourceDb.rawQuery("SELECT catalog_id,book_title,count(*),sum(state='completed'),"+
                    "sum(state='running'),sum(state='queued'),sum(state='paused'),sum(state='failed'),"+
                    "group_concat(CASE WHEN state='running' THEN chapter_title END,'、'),"+
                    "max(CASE WHEN state='failed' THEN error END) FROM chapter_downloads GROUP BY catalog_id ORDER BY min(created),catalog_id",null)){
                while(c.moveToNext()){
                    Group g=new Group();g.id=c.getString(0);g.title=c.getString(1);g.count=c.getInt(2);
                    g.done=c.getInt(3);g.running=c.getInt(4);g.waiting=c.getInt(5);g.paused=c.getInt(6);
                    g.failed=c.getInt(7);g.current=c.getString(8);g.error=c.getString(9);
                    groups.add(g);all.include(g);rows.add(g);
                }
            }
            for(Group g:groups)if(g.id.equals(selected)){
                int length=failed?g.failed:g.count;
                int first=Math.min(index,(length-1)/PAGE);
                int offset=first*PAGE;
                List<Object> detail=new ArrayList<>();
                if(length>PAGE)detail.add(new Pager(first,(length+PAGE-1)/PAGE));
                try(Cursor c=library.sourceDb.rawQuery("SELECT chapter_id,chapter_title,state,attempts,error,created,updated FROM chapter_downloads "+
                    "WHERE catalog_id=? "+(failed?"AND state='failed' ":"")+"ORDER BY ordinal,rowid LIMIT ? OFFSET ?",new String[]{selected,""+PAGE,""+offset})){
                    while(c.moveToNext())detail.add(new Library.DownloadTask(c.getString(0),g.id,g.title,c.getString(1),c.getString(2),c.getInt(3),c.getString(4),c.getLong(5),c.getLong(6)));
                }
                rows.addAll(rows.indexOf(g)+1,detail);
            }
        }
        long now=SystemClock.elapsedRealtime();
        for(Group g:groups){
            if(!sizes.containsKey(g.id)){
                try{
                    Library.Catalog catalog=library.load(g.id);
                    sizes.put(g.id,catalog.ids.size());
                    if(!catalog.cover.isEmpty()){
                        Library.SourceEntry source=library.sourceEntry(catalog.sourceId);
                        if(source!=null&&source.enabled&&source.host.equals(catalog.host))
                            urls.put(g.id,Source.url(catalog.cover,catalog.host).toString());
                    }
                }
                catch(Exception e){sizes.putIfAbsent(g.id,0);}
            }
            g.chapters=sizes.get(g.id);g.url=urls.getOrDefault(g.id,"");
            g.speed=queue.speed(g.id);
            g.eta=samples.computeIfAbsent(g.id,key->new Sample()).estimate(g,now);
        }
        all.speed=queue.speed(null);
        all.eta=samples.computeIfAbsent("*",key->new Sample()).estimate(all,now);
    }

    private static final class Pager {
        final int index,pages;
        Pager(int index,int pages){this.index=index;this.pages=pages;}
    }
    private LinearLayout pageBar(Pager p){
        LinearLayout row=screen.box(true);
        TextView previous=action("上一页",()->{page=p.index-1;refresh();});
        TextView next=action("下一页",()->{page=p.index+1;refresh();});
        previous.setEnabled(p.index>0);next.setEnabled(p.index+1<p.pages);
        previous.setAlpha(previous.isEnabled()?1f:.4f);next.setAlpha(next.isEnabled()?1f:.4f);
        screen.weight(row,previous);row.addView(screen.label((p.index+1)+" / "+p.pages,13,screen.ink));screen.weight(row,next);
        return row;
    }
    private final BaseAdapter adapter=new BaseAdapter(){
        public int getCount(){return items.size();}
        public Object getItem(int i){return items.get(i);}
        public long getItemId(int i){return i;}
        public int getViewTypeCount(){return 3;}
        public int getItemViewType(int i){return items.get(i) instanceof Group?0:items.get(i) instanceof Pager?1:2;}
        public View getView(int i,View old,ViewGroup parent){
            Object item=items.get(i);
            if(item instanceof Group)return card((Group)item,old);
            if(item instanceof Pager)return pageBar((Pager)item);
            return chapter((Library.DownloadTask)item,old);
        }
    };
    private final class Card {
        final LinearLayout root=screen.box(false),actions=screen.box(true);
        final TextView title=screen.label("",17,screen.ink),cover=screen.label("",13,screen.paper),
            counts=screen.label("",13,screen.muted),status=screen.label("",13,screen.accent),
            current=screen.label("",13,screen.ink),error=screen.label("",13,screen.ink);
        final ProgressBar progress=bar();
        final ImageView image=new ImageView(screen);
        Group bound;
        Card(){
            root.setTag(this);int pad=screen.dp(12);root.setPadding(pad,pad,pad,0);
            screen.round(root,screen.card,16);
            LinearLayout head=screen.box(true);root.addView(head);
            screen.round(cover,screen.accent,5);cover.setGravity(Gravity.CENTER);cover.setMaxLines(3);
            FrameLayout art=new FrameLayout(screen);head.addView(art,screen.dp(48),screen.dp(66));
            art.addView(cover,-1,-1);art.addView(image,-1,-1);image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            LinearLayout info=screen.box(false);info.setPadding(pad,0,0,0);screen.weight(head,info);
            title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);info.addView(title);
            info.addView(status);root.addView(counts);root.addView(progress,-1,screen.dp(10));
            current.setMaxLines(2);error.setMaxLines(2);root.addView(current);root.addView(error);root.addView(actions);
        }
    }
    private View card(Group g,View old){
        Card v=old==null?new Card():(Card)old.getTag();
        boolean same=v.bound!=null&&g.id.equals(v.bound.id);
        v.cover.setText(g.title.substring(0,g.title.offsetByCodePoints(0,Math.min(6,g.title.codePointCount(0,g.title.length())))));
        v.title.setText(g.title+(g.chapters==0?"":" · "+g.chapters+" 章"));
        v.status.setText(g.status()+" · "+rate(g));v.counts.setText(g.counts());
        v.progress.setMax(g.count);v.progress.setProgress(g.done,same);
        if(same&&g.done==g.count&&v.bound.done<g.count&&android.animation.ValueAnimator.areAnimatorsEnabled())
            v.status.animate().alpha(.4f).setDuration(120).withEndAction(()->v.status.animate().alpha(1f).setDuration(180).start()).start();
        if(!same){v.status.animate().cancel();v.status.setAlpha(1f);}
        v.bound=g;
        v.image.setImageBitmap(covers.get(g.url));
        if(fetchCovers&&!g.url.isEmpty()&&covers.get(g.url)==null&&showing()&&requested.add(g.url))
            images.execute(()->thumbnail(g.url,v));
        v.current.setVisibility(g.current==null?View.GONE:View.VISIBLE);v.current.setText("正在下载 · "+g.current);
        v.error.setVisibility(g.failed==0?View.GONE:View.VISIBLE);
        v.error.setText("查看失败章节 › "+g.error);
        v.error.setOnClickListener(view->{expanded=g.id;page=0;onlyFailures=true;refresh();});
        v.actions.removeAllViews();
        if(g.running+g.waiting>0)screen.weight(v.actions,action("暂停",()->change(()->queue.pause(g.id))));
        if(g.paused>0)screen.weight(v.actions,action("继续",()->change(()->queue.resume(g.id))));
        screen.weight(v.actions,action("打开目录",()->screen.loadCatalog(g.id)));
        screen.weight(v.actions,action(g.id.equals(expanded)?(onlyFailures?"全部任务":"收起章节"):"章节任务",()->{
            expanded=g.id.equals(expanded)&&!onlyFailures?null:g.id;page=0;onlyFailures=false;refresh();
        }));
        v.root.setOnClickListener(view->report(g.id));
        screen.weight(v.actions,action("报告",()->report(g.id)));
        return v.root;
    }
    private void report(String id){
        screen.run("统计本次下载",()->{
            Library.Catalog book=library.load(id);
            int cached=0,failed=0,finished=0,tasks=0,other=0;
            List<String> errors=new ArrayList<>();
            Map<String,Integer> origins=new TreeMap<>();
            {
                for(int i=0;i<book.ids.size();i++){
                    if(!library.cached(book.ids.get(i)))continue;
                    cached++;
                    String host=book.rows.optJSONObject(i).optString("originHost");
                    if(!host.isEmpty()){other++;origins.merge(host,1,Integer::sum);}
                }
                try(Cursor c=library.sourceDb.rawQuery("SELECT chapter_title,state,error FROM chapter_downloads WHERE catalog_id=? ORDER BY ordinal",new String[]{id})){
                    while(c.moveToNext()){
                        tasks++;
                        if("completed".equals(c.getString(1)))finished++;
                        if("failed".equals(c.getString(1))){
                            failed++;
                            if(errors.size()<30)errors.add(c.getString(0)+" · "+c.getString(2));
                        }
                    }
                }
            }
            String summary="目录已缓存 "+cached+" / "+book.ids.size()+" · 未缓存 "+(book.ids.size()-cached)
                +"\n任务 "+tasks+" · 完成 "+finished+" · 失败 "+failed+" · 未结束 "+(tasks-finished-failed)
                +"\n已缓存补章 "+other;
            for(Map.Entry<String,Integer> entry:origins.entrySet())summary+="\n"+entry.getKey()+" · "+entry.getValue()+" 章";
            String text=summary;
            return (Runnable)()->{
                LinearLayout l=screen.sheet("下载报告");
                l.addView(screen.label(book.title,18,screen.ink));
                l.addView(screen.label(text,15,screen.ink));
                l.addView(screen.button("全书核对",()->new AuditPanel(screen,book).scan()));
                l.addView(screen.button("重新检测缺失章节",()->screen.inspectAgain(book)));
                l.addView(screen.action("返回下载管理",screen::downloadManager));
                if(!errors.isEmpty())l.addView(screen.label("失败详情（前 30 条）\n"+String.join("\n",errors),14,screen.ink));
                l.addView(screen.label(book.inspection.isEmpty()?"本目录尚未检测":book.inspection,14,screen.muted));
                screen.displaySheet(l);
            };
        },Runnable::run);
    }
    // No additional image requests while chapters are active. Cache only bounded thumbnails.
    private void thumbnail(String url,Card card){
        if(!queue.online()||!queue.isIdle())return;
        Call call=Source.client.newCall(new Request.Builder().url(url).build());
        calls.add(call);
        try(Response r=call.execute()){
            if(!r.isSuccessful()||r.body()==null||r.body().contentLength()>524288)return;
            okio.BufferedSource source=r.body().source();
            if(source.request(524289))return;
            byte[] data=source.readByteArray();
            BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(data,0,data.length,opts);
            if(opts.outWidth<=0||opts.outHeight<=0||opts.outWidth>4096||opts.outHeight>4096)return;
            opts.inJustDecodeBounds=false;opts.inSampleSize=1;
            while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>256)opts.inSampleSize*=2;
            Bitmap bmp=BitmapFactory.decodeByteArray(data,0,data.length,opts);
            if(bmp==null)return;
            covers.put(url,bmp);
            ui.post(()->{if(showing()&&card.bound.url.equals(url))card.image.setImageBitmap(bmp);});
        }catch(java.io.IOException ignored){ /* keep the title cover */ }
        finally{calls.remove(call);}
    }
    private View chapter(Library.DownloadTask task,View old){
        LinearLayout row=old==null?screen.box(false):(LinearLayout)old;
        if(old==null){row.addView(screen.label("",14,screen.ink));row.addView(screen.label("",12,screen.muted));row.addView(screen.box(true));}
        String state=task.state;
        boolean failed=Library.DOWNLOAD_FAILED.equals(state),done=Library.DOWNLOAD_COMPLETED.equals(state),paused=Library.DOWNLOAD_PAUSED.equals(state);
        String label=failed?"失败":done?"已完成":paused?"暂停":Library.DOWNLOAD_RUNNING.equals(state)?"下载中":"待下载";
        ((TextView)row.getChildAt(0)).setText(task.chapterTitle+" · "+label);
        ((TextView)row.getChildAt(1)).setText("尝试 "+task.attempts+" 次"+(task.error.isEmpty()?"":" · "+task.error));
        LinearLayout actions=(LinearLayout)row.getChildAt(2);actions.removeAllViews();
        if(failed||paused)actions.addView(action("重试本章",()->change(()->queue.retry(task.id))));
        if(failed)actions.addView(action("换源重试",()->screen.alternate(task)));
        if(done)actions.addView(action("重新下载",()->confirm("重新下载本章","验证通过后将替换本章的离线缓存。",()->queue.retry(task.id))));
        return row;
    }
}
