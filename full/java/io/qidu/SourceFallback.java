// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.io.InterruptedIOException;
import java.util.*;
import io.qidu.Library.Catalog;
import io.qidu.Library.SourceEntry;

/** Resolve a chapter without replacing the shelf identity, URLs or reading position. */
final class SourceFallback {
    private final Library library;
    private static final class Cached {
        final long time=android.os.SystemClock.elapsedRealtime();
        final Catalog catalog;
        Cached(Catalog catalog){this.catalog=catalog;}
    }
    private final LinkedHashMap<String,Cached> recent=new LinkedHashMap<>(4,.75f,true);
    SourceFallback(Library library){this.library=library;}
    static void checkCancelled()throws InterruptedIOException{
        Source.CallGroup group=Source.currentGroup();
        if(Thread.currentThread().isInterrupted()||group!=null&&group.isCancelled())throw new InterruptedIOException("已取消");
    }
    static boolean sameBook(Catalog base,String name,String author){
        return base.title.trim().equals(name.trim())&&(base.author.trim().isEmpty()||author.trim().isEmpty()
            ||base.author.trim().equals(author.trim()));
    }
    static int unique(Catalog book,String target)throws Exception{
        int number=TocAudit.number(target),pos=-1;
        String subtitle=TocAudit.subtitle(target),volume=TocAudit.volume(target);
        if(subtitle.length()<2||subtitle.matches("[0-9]+"))return -1;
        for(int i=0;i<book.ids.size();i++){
            String name=book.name(i);
            if(!TocAudit.subtitle(name).equals(subtitle)||TocAudit.number(name)!=number)continue;
            String v=TocAudit.volume(name);
            if(!volume.isEmpty()&&!v.isEmpty()&&!v.equals(volume))continue;
            if(pos>=0)return -1;
            pos=i;
        }
        return pos;
    }
    static int match(Catalog base,int index,Catalog other)throws Exception{
        if(!sameBook(base,other.title,other.author)||base.sourceId.equals(other.sourceId))return -1;
        String name=base.name(index);
        if(unique(base,name)!=index)return -1;
        int found=unique(other,name);
        if(found<0)return -1;
        // A missing author or number needs independent evidence from a neighbour.
        if(base.author.trim().isEmpty()||other.author.trim().isEmpty()||TocAudit.number(name)<0){
            for(int d:new int[]{-1,1}){
                if(index+d<0||index+d>=base.ids.size()||found+d<0||found+d>=other.ids.size())continue;
                if(unique(other,base.name(index+d))==found+d)return found;
            }
            return -1;
        }
        return found;
    }
    List<SourceEntry> candidates(Catalog base,String excluded){
        List<SourceEntry> all=new ArrayList<>(library.sources()),list=new ArrayList<>();
        String preferred=library.str("fallback:"+base.id);
        Set<String> seen=new HashSet<>();
        all.sort(Comparator.comparingInt(e->e.id.equals(preferred)?0:1));
        for(SourceEntry e:all){
            if(!e.enabled||e.id.equals(excluded)||e.id.equals(base.sourceId))continue;
            if(seen.add(e.host))list.add(e);
        }
        if(list.size()<15)for(SourceEntry e:all){
            if(e.enabled&&!e.id.equals(excluded)&&!e.id.equals(base.sourceId)&&!list.contains(e))list.add(e);
            if(list.size()>=15)break;
        }
        return list.subList(0,Math.min(15,list.size()));
    }
    Catalog find(Catalog base,Source source)throws Exception{
        checkCancelled();
        String key=Library.key(source.raw+"\n"+base.title+"\n"+base.author);
        synchronized(recent){
            Cached cached=recent.get(key);
            if(cached!=null&&android.os.SystemClock.elapsedRealtime()-cached.time<300000)return cached.catalog;
        }
        WebsiteAdapter.BookInfo hit=null;
        for(WebsiteAdapter.BookInfo b:Library.createAdapter(source).search(base.title)){
            if(!sameBook(base,b.name,b.author))continue;
            if(hit!=null)throw new Source.Invalid("同名作品不唯一");
            hit=b;
        }
        if(hit==null)throw new Source.Invalid("未找到同名作品");
        checkCancelled();
        Catalog result=new Catalog(base.title,hit.url,library.inspectCatalog(source,hit.url).rows,source.id).metadata("",hit.author);
        synchronized(recent){
            recent.put(key,new Cached(result));
            if(recent.size()>3)recent.remove(recent.keySet().iterator().next());
        }
        return result;
    }
    // Serialize fallback traffic, including concurrent background tasks for the same failed book.
    synchronized long recover(Catalog base,int index,String taskId,Exception cause)throws Exception{
        checkCancelled();
        if(!library.db.getBoolean("autoSwitch",false)||cause instanceof InterruptedException)throw cause;
        String excluded=base.rows.getJSONObject(index).optString("originSource",base.sourceId);
        long start=android.os.SystemClock.elapsedRealtime();
        for(SourceEntry e:candidates(base,excluded)){
            checkCancelled();
            if(!library.db.getBoolean("autoSwitch",false)||android.os.SystemClock.elapsedRealtime()-start>90000)break;
            if(taskId!=null&&!library.downloadTaskActive(taskId))throw new InterruptedIOException();
            String body;
            try{
                Source source=library.source(e.id);
                Catalog other=find(base,source);
                int pos=match(base,index,other);
                if(pos<0)continue;
                checkCancelled();
                body=Library.createAdapter(source).chapter(other.name(pos),other.rows.getJSONObject(pos).getString("url"));
                Source.validateChapter(base.name(index),body);
                if(body.trim().length()<300||!library.source(e.id).raw.equals(source.raw))continue;
            }catch(Exception failure){checkCancelled();continue;}
            checkCancelled();
            if(!library.db.getBoolean("autoSwitch",false))throw cause;
            long bytes=library.saveChapter(base,index,taskId,body,e.id,false);
            library.db.edit().putString("fallback:"+base.id,e.id).apply();
            return bytes;
        }
        cause.addSuppressed(new Source.Invalid("没有找到可验证的同名章节"));
        throw cause;
    }
}
