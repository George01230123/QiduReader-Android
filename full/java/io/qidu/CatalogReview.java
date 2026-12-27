package io.qidu;

import android.widget.*;
import java.util.*;
import org.json.*;
import io.qidu.Library.Catalog;

/** A single user request. Inspection never writes a catalog or starts a task until accepted. */
final class CatalogReview {
    private final FullMain ui;
    private final Library library;
    private final Catalog old;
    private final int mode,first,last;
    private final String current;
    private Catalog fresh;
    private TocAudit audit;
    private String note="";
    private final Set<String> supplements=new HashSet<>();
    CatalogReview(FullMain ui,Catalog old,int mode,int first,int last){
        this.ui=ui;library=ui.library;this.old=old;this.mode=mode;this.first=first;this.last=last;
        current=ui.currentBook!=null&&ui.currentBook.id.equals(old.id)?ui.id:library.str("last:"+old.id);
    }
    private Catalog catalog(JSONArray rows,String source)throws Exception{
        return new Catalog(old.title,old.url,rows,source,old.id).metadata(old.cover,old.author).extendedMetadata(old.intro,old.latestChapter);
    }
    void fetch(boolean alwaysShow){
        ui.run("核对完整目录",()->{
            try{
                note="";supplements.clear();
                Source source=library.sourceForCatalog(old);
                TocAudit result=library.inspectCatalog(source,old.url);
                if(result.missing>0||result.malformed>0||result.grade.equals("C")){
                    try{
                        Thread.sleep(400);
                        TocAudit retry=library.inspectCatalog(source,old.url);
                        Set<String> links=new HashSet<>();
                        for(int i=0;i<retry.rows.length();i++)links.add(retry.rows.getJSONObject(i).getString("url"));
                        boolean covers=true;
                        for(int i=0;i<result.rows.length();i++)if(!links.contains(result.rows.getJSONObject(i).getString("url"))){covers=false;break;}
                        if(covers&&retry.malformed<=result.malformed)result=retry;
                        if(!covers)result.issue("C","复查返回的章节链接不一致");
                        note=covers?"已重新获取并检查分页。":"两次返回不一致，保留第一次结果。";
                    }catch(java.io.IOException e){note="复查失败，保留首次目录。"+Repository.explain(e);}
                }
                JSONArray retained=TocRepair.retain(old,result.rows);
                if(retained!=result.rows){
                    int extra=retained.length()-result.rows.length();
                    result=recheck(result,retained);
                    result.issue("C","保留旧目录中的 "+extra+" 条链接，含既有补章或已下架条目，请核对。");
                }
                audit=result;fresh=catalog(audit.rows,source.id);
                return (Runnable)()->{
                    if(alwaysShow||audit.grade.equals("C")||audit.missing>0)show();
                    else{
                        if(audit.grade.equals("B"))ui.toast("目录有编号提示，可在下载报告中复查");
                        accept(false);
                    }
                };
            }catch(Exception error){return (Runnable)()->blocked(error);}
        },Runnable::run);
    }
    private static TocAudit recheck(TocAudit previous,JSONArray rows)throws Exception{
        TocAudit result=TocAudit.analyze(rows);
        result.malformed+=Math.max(0,previous.malformed-result.malformed);
        result.duplicates+=previous.skipped;result.skipped=previous.skipped;result.moved+=previous.moved;
        if(previous.rows==rows)result.abnormal.addAll(previous.abnormal);
        for(String text:previous.issues)if(!text.contains("未识别到编号")&&!result.issues.contains(text))result.issue(previous.grade,text);
        return result;
    }
    void blocked(Exception error){
        LinearLayout l=ui.sheet("目录暂时无法检测");
        l.addView(ui.label(old.title+" · "+old.host,16,ui.ink));
        l.addView(ui.label(Repository.explain(error)+"\n本次未取得完整目录，无法评定目录质量。已有缓存仍可阅读，下载任务保留。",15,ui.ink));
        if(!Repository.details(error).isEmpty())l.addView(ui.action("本次请求诊断",()->new android.app.AlertDialog.Builder(ui)
            .setTitle("请求诊断 · 查询参数已隐藏").setMessage(Repository.details(error)).setPositiveButton("关闭",null).show()));
        l.addView(ui.action("分阶段网络诊断",()->ui.diagnose(old.url)));
        l.addView(ui.button("重新获取目录",()->fetch(true)));
        l.addView(ui.action("返回原目录",()->ui.catalog(old)));
        l.addView(ui.action("取消本次下载",ui::closePanel));ui.displaySheet(l);
    }
    private void show(){
        LinearLayout l=ui.sheet("目录检测 · "+audit.grade+" 级");
        l.addView(ui.label(old.title+" · "+old.host,16,ui.ink));
        l.addView(ui.label(audit.summary()+"\n"+note,14,ui.ink));
        l.addView(ui.label("缺号不代表正文缺失。同名不同链接会保留，正文下载后再校验。",13,ui.muted));
        l.addView(ui.button(mode<0?"保存目录并返回":mode==0?"继续下载全部可用章节":"按原选择继续下载",()->accept(false)));
        if(mode>=0&&!audit.abnormal.isEmpty()){
            l.addView(ui.button("只下载正常章节",()->accept(false,true)));
            l.addView(ui.button("只下载异常章节及跳号相邻章",()->accept(true)));
        }
        if(!audit.gaps.isEmpty())l.addView(ui.button("尝试修复缺章 · 从其他书源补齐",()->
            new android.app.AlertDialog.Builder(ui).setTitle("匹配其他书源？")
                .setMessage("先核对书架中的同名书。若无法匹配，将向最多三个其他已启用站点发送书名查询。")
                .setNegativeButton("取消",null).setPositiveButton("继续",(d,i)->repair()).show()));
        LinearLayout row=ui.box(true);l.addView(row);
        ui.weight(row,ui.action("重新获取目录",()->fetch(true)));
        ui.weight(row,ui.action("重新检测缺章",()->ui.run("重新检测",()->recheck(audit,fresh.rows),a->{audit=a;show();})));
        l.addView(ui.action("取消本次下载",ui::closePanel));
        if(!audit.issues.isEmpty()){
            l.addView(ui.label("检测明细 · 最多显示 300 条",15,ui.ink));
            l.addView(ui.label(String.join("\n\n",audit.issues),14,ui.ink));
        }
        ui.displaySheet(l);
    }
    private void repair(){
        ui.run("匹配同名书的备用目录",()->{
            int matched=0,checked=0;
            Catalog base=fresh;
            for(String id:library.books()){
                if(id.equals(old.id)||!library.str("title:"+id).equals(old.title))continue;
                if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                try{
                    Catalog other=library.load(id);
                    if(other.host.equals(old.host))continue;
                    Source source=library.sourceForCatalog(other);
                    checked++;
                    JSONArray merged=TocRepair.merge(base,other);
                    if(merged.length()==base.ids.size()&&checked<=3){
                        Catalog updated=new Catalog(other.title,other.url,library.inspectCatalog(source,other.url).rows,source.id,other.id).metadata(other.cover,other.author).extendedMetadata(other.intro,other.latestChapter);
                        merged=TocRepair.merge(base,updated);
                    }
                    if(merged.length()>base.ids.size()){
                        matched+=merged.length()-base.ids.size();
                        base=catalog(merged,base.sourceId);
                    }
                }catch(Exception ignored){if(Thread.currentThread().isInterrupted())throw new InterruptedException();}
                if(checked>=5)break;
            }
            if(matched==0){
                Set<String> tried=new HashSet<>();
                for(Library.SourceEntry entry:library.sources()){
                    if(!entry.enabled||entry.host.equals(old.host)||!tried.add(entry.host))continue;
                    if(tried.size()>3)break;
                    if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                    try{
                        Source s=library.source(entry.id);
                        JSONArray hits=ui.searchRows(library.adapter(s.id).search(old.title));
                        JSONObject match=null;
                        for(int i=0;i<hits.length();i++){
                            JSONObject hit=hits.getJSONObject(i);
                            if(!old.title.equals(hit.optString("name")))continue;
                            String author=hit.optString("author");
                            if(!old.author.isEmpty()&&!author.isEmpty()&&!old.author.equals(author))continue;
                            if(match!=null){match=null;break;}
                            match=hit;
                        }
                        if(match==null)continue;
                        String url=match.getString("url");
                        Catalog other=new Catalog(old.title,url,library.inspectCatalog(s,url).rows,s.id).metadata("",match.optString("author"));
                        checked++;
                        JSONArray merged=TocRepair.merge(base,other);
                        if(merged.length()>base.ids.size()){
                            matched+=merged.length()-base.ids.size();
                            base=catalog(merged,base.sourceId);break;
                        }
                    }catch(Exception error){if(Thread.currentThread().isInterrupted())throw new InterruptedException();}
                }
            }
            if(matched>0){
                audit=recheck(audit,base.rows);
                fresh=catalog(audit.rows,base.sourceId);
                for(int i=0;i<fresh.ids.size();i++)if(fresh.rows.getJSONObject(i).has("originSource")){
                    audit.abnormal.add(i);supplements.add(fresh.ids.get(i));
                }
                audit.issue("C","匹配 "+matched+" 条补章候选，下载成功并通过正文校验后才计为完成。");
            }
            note=matched==0?"未找到可靠匹配。请从另一站点打开同名书并阅读一章加入书架，再试一次。":"核对了 "+checked+" 个备用目录。";
            return true;
        },ok->show());
    }
    private void accept(boolean abnormalOnly){accept(abnormalOnly,false);}
    private void accept(boolean abnormalOnly,boolean normalOnly){
        ui.run(mode<0?"更新目录":"加入下载队列",()->{
            List<Integer> selected=mode<0?new ArrayList<>():ChapterSelection.choose(fresh,mode,first,last,current);
            if(normalOnly){
                selected.removeIf(audit.abnormal::contains);
                if(selected.isEmpty())throw new Source.Invalid("所选范围内没有正常条目");
            }
            if(abnormalOnly){
                selected.removeIf(i->!audit.abnormal.contains(i)&&!supplements.contains(fresh.ids.get(i)));
                if(selected.isEmpty())throw new Source.Invalid("所选范围内没有可下载的异常条目");
            }
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            fresh.report(audit.summary()+"\n"+String.join("\n",audit.issues));
            library.storeComplete(fresh);
            if(mode<0)return 0;
            int added=library.enqueueDownloads(fresh,selected);
            ui.downloadQueue.start();
            return added;
        },count->{
            if(ui.currentBook!=null&&ui.currentBook.id.equals(fresh.id)){ui.currentBook=fresh;ui.selected=fresh.ids.indexOf(ui.id);}
            if(mode<0){ui.catalog(fresh);return;}
            ui.toast(count==0?"所选章节已缓存或已有任务，请检查暂停状态":"已加入 "+count+" 章");
            ui.downloadManager();
        });
    }
}
