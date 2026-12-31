// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.app.AlertDialog;
import android.net.*;
import android.view.WindowManager;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import io.qidu.Library.Catalog;
import io.qidu.Library.SourceEntry;

final class AuditPanel {
    final FullMain app;
    final Library library;
    final Catalog book;
    final ConnectivityManager network;
    final Set<Integer> complete=ConcurrentHashMap.newKeySet();
    final Set<Integer> working=ConcurrentHashMap.newKeySet();
    final AtomicInteger matched=new AtomicInteger(),diff=new AtomicInteger(),sites=new AtomicInteger();
    final AtomicInteger errors=new AtomicInteger();
    private Network wifi;
    AuditPanel(FullMain app,Catalog book){
        this.app=app;this.book=book;library=app.library;
        network=app.getSystemService(ConnectivityManager.class);
    }
    void scan(){app.run("逐条读取本地正文",()->new BookAudit(library,book).scan(),this::report);}
    private void report(BookAudit audit){
        LinearLayout l=app.sheet("全书核对");
        l.addView(app.label(book.title+" · "+book.host,16,app.ink));
        l.addView(app.label(audit.summary(),14,app.ink));
        l.addView(app.label("按本地文件核对标题、正文和重复内容。跨站核对会比对两份正文各处的有序片段，不代表逐字一致。缺号和同名条目需要单独核实。",13,app.muted));
        NumberReview review=audit.numbering;
        if(!review.changes.isEmpty())l.addView(app.button("对照外部目录核实编号",()->reviewNumbers(audit,false)));
        if(review.saved)l.addView(app.button("撤销本书的编号校订",()->reviewNumbers(audit,true)));
        NoticeAudit notices=audit.notices;
        if(!notices.proposals.isEmpty())l.addView(app.button("检查公告后重复的正文",()->{
            StringBuilder names=new StringBuilder("仅在阅读时折叠重复段落。保留原文件，可在全书核对中恢复。");
            for(int i:notices.proposals.keySet())names.append("\n").append(i+1).append(" · ").append(book.name(i));
            new AlertDialog.Builder(app).setTitle("折叠公告后的重复正文？").setMessage(names)
                .setNegativeButton("取消",null).setPositiveButton("折叠重复段落",(d,w)->{
                    android.content.SharedPreferences.Editor edit=library.db.edit();
                    for(Map.Entry<Integer,String> e:notices.proposals.entrySet())
                        edit.putString("fold:"+book.ids.get(e.getKey()),e.getValue());
                    edit.apply();scan();
                }).show();
        }));
        if(!notices.folded.isEmpty())l.addView(app.button("恢复 "+notices.folded.size()+" 条公告的完整显示",()->{
            android.content.SharedPreferences.Editor edit=library.db.edit();
            for(int i:notices.folded)edit.remove("fold:"+book.ids.get(i));
            edit.apply();scan();
        }));
        if(!audit.corrections.isEmpty())l.addView(app.button("核实正文内的章节标题",()->{
            StringBuilder preview=new StringBuilder("只修正目录显示，原文件及进度保留。");
            for(Map.Entry<Integer,String> e:audit.corrections.entrySet())
                preview.append("\n").append(e.getKey()+1).append(" · ").append(book.name(e.getKey())).append(" → ").append(e.getValue());
            new AlertDialog.Builder(app).setTitle("修正重复标题？").setMessage(preview)
                .setNegativeButton("取消",null).setPositiveButton("保存修正",(d,w)->app.run("保存目录",audit::corrected,next->{
                    if(app.currentBook!=null&&app.currentBook.id.equals(next.id)){
                        app.currentBook=next;app.selected=next.ids.indexOf(app.id);
                    }
                    new AuditPanel(app,next).scan();
                })).show();
        }));
        if(!audit.missing.isEmpty())l.addView(app.button("补齐未缓存的 "+audit.missing.size()+" 条",()->app.enqueueDownloads(book,audit.missing)));
        if(audit.toc.moved>0)l.addView(app.button("保存已核对的顺序",()->{
            app.run("保存顺序",()->{
                Catalog next=new Catalog(book.title,book.url,audit.toc.rows,book.sourceId,book.id)
                    .metadata(book.cover,book.author).extendedMetadata(book.intro,book.latestChapter).report(audit.toc.summary());
                library.storeComplete(next);
                return next;
            },next->{
                if(app.currentBook!=null&&app.currentBook.id.equals(next.id)){
                    app.currentBook=next;app.selected=next.ids.indexOf(app.id);
                }
                new AuditPanel(app,next).scan();
            });
        }));
        l.addView(app.button("Wi-Fi 跨站核对正文",()->new AlertDialog.Builder(app).setTitle("核对《"+book.title+"》？")
            .setMessage("向最多 4 个其他已启用站点查询书名并读取同名章节，可能耗时很长并消耗较多流量。核对时屏幕常亮，可取消。只保存核对结果，不覆盖原文。")
            .setNegativeButton("取消",null).setPositiveButton("开始核对",(d,i)->new AuditPanel(app,book).compare()).show()));
        l.addView(app.button("换源与补章",()->app.repairOptions(book)));
        l.addView(app.button("返回下载管理",app::downloadManager));
        if(!audit.issues.isEmpty())l.addView(app.label("正文核对明细（最多 250 条）\n"+String.join("\n",audit.issues),14,app.ink));
        if(!audit.toc.issues.isEmpty())l.addView(app.label(String.join("\n",audit.toc.issues),14,app.muted));
        if(!audit.details.isEmpty())l.addView(app.label("核对依据\n"+String.join("\n",audit.details.subList(0,Math.min(300,audit.details.size()))),13,app.muted));
        if(!attempts.isEmpty())l.addView(app.label("本轮记录\n"+String.join("\n",attempts),13,app.muted));
        app.displaySheet(l);
    }
    private void reviewNumbers(BookAudit audit,boolean undo){
        String message=undo?"恢复书源卷内编号，移除人工核实标记。保留正文和阅读进度。":
            "请逐项与独立的连续章序目录比对，确认全部相邻且没有漏章后再保存。正文序号不计公告。只校订重号，保留原始文件。\n\n"+
            String.join("\n\n",audit.numbering.preview);
        new AlertDialog.Builder(app).setTitle(undo?"撤销编号校订？":"核实 "+audit.numbering.changes.size()+" 处编号")
            .setMessage(message).setNegativeButton("取消",null).setPositiveButton(undo?"撤销校订":"已逐项核实，保存",
                (d,w)->app.run("保存校订",()->audit.saveReview(true,undo),next->{
                    if(app.currentBook!=null&&app.currentBook.id.equals(next.id)){
                        app.currentBook=next;app.selected=next.ids.indexOf(app.id);
                    }
                    if(app.localCatalog==book)app.localCatalog=next;
                    new AuditPanel(app,next).scan();
                })).show();
    }
    private void check()throws IOException{
        SourceFallback.checkCancelled();
        NetworkCapabilities caps=network.getNetworkCapabilities(wifi);
        if(caps==null||!wifi.equals(network.getActiveNetwork())||!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            ||!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN))throw new InterruptedIOException("Wi-Fi 已切换或不可用，核对结果已保留");
    }
    private void compare(){
        wifi=network.getActiveNetwork();
        if(wifi==null){app.toast("请先连接 Wi-Fi");return;}
        app.run("匹配其他站点",()->{
            check();
            Map<String,List<String>> groups=new LinkedHashMap<>();
            for(SourceEntry e:library.fallback.candidates(book,book.sourceId)){
                if(e.host.equals(book.host)||groups.size()>=4&&!groups.containsKey(e.host))continue;
                groups.computeIfAbsent(e.host,k->new ArrayList<>()).add(e.id);
            }
            if(groups.isEmpty())throw new Source.Invalid("还没有启用其他站点");
            ExecutorService pool=Executors.newFixedThreadPool(groups.size());
            List<Future<?>> jobs=new ArrayList<>();
            try{
                for(List<String> ids:groups.values())jobs.add(pool.submit(()->{visit(ids);return true;}));
                while(true){
                    check();
                    boolean done=true;
                    for(Future<?> job:jobs)if(!job.isDone())done=false;
                    if(done)break;
                    final String summary="跨站核对 · "+sites.get()+" 个站点\n相符 "+matched.get()+" · 差异待复核 "+diff.get()+" · 请求异常 "+errors.get()
                        +"\n下载队列与核对并行，已核实结果会保留。";
                    TextView status=app.runningStatus;
                    if(status!=null)app.runOnUiThread(()->status.setText(summary));
                    Thread.sleep(1500);
                }
                for(Future<?> job:jobs)job.get();
                if(sites.get()==0)throw new Source.Invalid("未找到可核对的备用目录");
            }finally{pool.shutdownNow();}
            return new BookAudit(library,book).scan();
        },this::report);
        if(app.panel!=null)app.panel.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    final Queue<String> attempts=new ConcurrentLinkedQueue<>();
    void note(int i,String host,String status){
        if(attempts.size()<600)attempts.add((i+1)+" "+host+" "+status);
    }
    static String key(String name){
        String subtitle=TocAudit.subtitle(name);
        return subtitle.isEmpty()||subtitle.matches("[0-9]+")?"":TocAudit.number(name)+"|"+subtitle;
    }
    static Map<String,Integer> index(Catalog c){
        Map<String,Integer> entries=new HashMap<>();
        for(int i=0;i<c.ids.size();i++){
            String k=key(c.name(i));
            if(!k.isEmpty())entries.merge(k,i,(a,b)->-1);
        }
        return entries;
    }
    // Two unique flanking titles can nominate a comparison, never a replacement.
    static int candidate(Catalog local,int i,Catalog other,Map<String,Integer> there){
        String name=local.name(i);
        int exact=there.getOrDefault(key(name),-1);
        if(exact>=0)return exact;
        int n=TocAudit.number(name);
        if(n<1||i==0||i+1>=local.ids.size())return -1;
        int left=there.getOrDefault(key(local.name(i-1)),-1);
        int right=there.getOrDefault(key(local.name(i+1)),-1);
        if(left<0||right!=left+2||TocAudit.number(other.name(left+1))!=n)return -1;
        return left+1;
    }
    private void visit(List<String> ids)throws Exception{
        for(String id:ids){
            check();
            Source source;Catalog other;
            try{
                source=library.source(id);
                other=library.fallback.find(book,source);
            }catch(Exception e){check();errors.incrementAndGet();continue;}
            sites.incrementAndGet();
            Map<String,Integer> there=index(other);
            List<Integer> pending=new ArrayList<>();
            int[] targets=new int[book.ids.size()];
            for(int i=0;i<targets.length;i++){
                int pos=candidate(book,i,other,there);
                if(pos<0)continue;
                String v=TocAudit.volume(book.name(i)),otherV=TocAudit.volume(other.name(pos));
                if(!v.isEmpty()&&!otherV.isEmpty()&&!v.equals(otherV))continue;
                targets[i]=pos;pending.add(i);
            }
            int failures=0;
            while(!pending.isEmpty()){
                check();
                boolean downloading=!app.downloadQueue.isIdle();
                for(Iterator<Integer> it=pending.iterator();it.hasNext();){
                    int i=it.next();
                    if(complete.contains(i)){it.remove();continue;}
                    String chapter=book.ids.get(i);
                    if(!library.cached(chapter)){
                        if(!downloading)it.remove();
                        continue;
                    }
                    if(!working.add(i))continue;
                    it.remove();
                    try{
                        if(complete.contains(i)||source.host.equals(library.cachedHost(chapter)))continue;
                        File dir=new File(library.root,chapter);
                        String local=BookAudit.local(dir,book.name(i),BookAudit.original(book,i));
                        String stamp=BookAudit.stamp(BookAudit.proofName(book,i),local);
                        if(BookAudit.evidence(dir,stamp).startsWith("ok:")){
                            if(complete.add(i))matched.incrementAndGet();
                            continue;
                        }
                        if(local.length()<120){note(i,source.host,"不足120字符");continue;}
                        check();
                        if(!source.raw.equals(library.source(id).raw))return;
                        int pos=targets[i];
                        String remote=Library.createAdapter(source).chapter(other.name(pos),other.rows.getJSONObject(pos).getString("url"));
                        String normalized=BookAudit.normalize(remote);
                        boolean ok=BookAudit.agrees(local,normalized);
                        note(i,source.host,(ok?"相符 ":"差异 ")+local.length()+"/"+normalized.length()
                            +(ok?"":" 片段 "+BookAudit.overlap(local,normalized)+"/"+BookAudit.overlap(normalized,local))
                            +(normalized.contains(local)?" 对方含本地全文":local.contains(normalized)?" 本地含对方全文":""));
                        BookAudit.record(dir,stamp,(ok?"ok:":"diff:")+source.host);
                        if(ok){if(complete.add(i))matched.incrementAndGet();}else diff.incrementAndGet();
                        failures=0;
                        Thread.sleep(500);
                    }catch(InterruptedException e){throw e;}
                    catch(Exception failure){
                        check();errors.incrementAndGet();
                        note(i,source.host,"失败 "+failure.getClass().getSimpleName());
                        if(++failures>=4){
                            note(i,source.host,"连续失败，暂停该站，未尝试 "+pending.size()+" 条");
                            return;
                        }
                        Thread.sleep(1200L*failures);
                    }finally{working.remove(i);}
                }
                if(!pending.isEmpty())Thread.sleep(1500);
            }
            return;
        }
    }
}
