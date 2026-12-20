// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import java.io.IOException;
import java.util.*;
import org.json.*;

/** Record coordinates use the same UTF-16 units as Book.Row and TextView. */
final class ReaderRecords {
    private final Main host;
    private final Book book;
    private final String key,group,id;
    private final HashMap<Integer,List<JSONObject>> highlights=new HashMap<>();
    final ArrayList<JSONObject> items=new ArrayList<>();

    ReaderRecords(Main m){
        host=m;book=m.book;group=m.bookmarkGroup();id=m.id;
        key=group+"readerRecords.v1";
        boolean migrate=!m.prefs.contains(key);
        String data=m.prefs.getString(migrate?group+"bookmarks":key,"[]");
        try{
            JSONArray list=new JSONArray(data);
            for(int i=0;i<list.length();i++){
                JSONObject item=list.optJSONObject(i);
                if(item==null)continue;
                if(migrate){
                    String oldId=item.optString("id",id);
                    int pos=item.optInt("pos",-1);
                    item.put("uid",UUID.randomUUID().toString()).put("kind","bookmark")
                        .put("book_id",group).put("id",oldId).put("end",pos)
                        .put("chapter_id",oldId.equals(id)&&book.find(pos)>=0?chapterId(book.find(pos)):oldId)
                        .put("created",0).put("legacy",true);
                }
                items.add(item);
            }
            // Leave the original array intact as a rollback copy, including unknown fields.
            if(migrate&&!items.isEmpty())persist();
        }catch(JSONException e){
            // Never overwrite an unreadable collection without keeping its exact contents.
            m.prefs.edit().putString(key+".unreadable",data).apply();
            m.toast("阅读记录格式异常，已保留原始数据");
        }
        indexHighlights();
    }

    private String chapterId(int row){
        return group.equals(id)?id+"#"+book.chapterIndex(row):id;
    }

    private String slice(int start,int end)throws IOException{
        if(end<=start)return "";
        StringBuilder out=new StringBuilder(end-start);
        for(int i=book.find(start);i>=0&&i<book.rows.size();i++){
            Book.Row row=book.rows.get(i);
            if(row.start>=end)break;
            out.append(book.read(i),Math.max(0,start-row.start),Math.min(row.len,end-row.start));
        }
        return out.toString();
    }

    JSONObject create(String kind,int start,int end)throws Exception{
        int row=book.find(start);
        if(row<0||end<start||end>book.length)throw new IOException("文字位置无效");
        int chapter=book.chapterIndex(row);
        String title=host.chapter(row);
        if(chapter<0)title=host.prefs.getString(id+"name",title);
        int limit=end>start?end:Math.min(start+65,book.length);
        String quote=slice(start,limit);
        if(end==start&&Character.isHighSurrogate(quote.charAt(quote.length()-1))){
            quote=quote.substring(0,quote.length()-1);limit--;
        }
        String prefix=slice(Math.max(0,start-32),start),suffix=slice(limit,Math.min(book.length,limit+32));
        if(!prefix.isEmpty()&&Character.isLowSurrogate(prefix.charAt(0)))prefix=prefix.substring(1);
        if(!suffix.isEmpty()&&Character.isHighSurrogate(suffix.charAt(suffix.length()-1)))suffix=suffix.substring(0,suffix.length()-1);
        return new JSONObject().put("uid",UUID.randomUUID().toString()).put("kind",kind)
            .put("book_id",group).put("chapter_id",chapterId(row)).put("id",id)
            .put("pos",start).put("end",end).put("heading",title).put("percent",100L*start/book.length)
            .put("created",System.currentTimeMillis()).put("quote",quote)
            .put("prefix",prefix).put("suffix",suffix)
            .put("chapterOffset",chapter<0?start:start-book.rows.get(book.chapters[chapter]).start)
            .put("name","").put("body","").put("tags","");
    }

    private void persist(){
        host.prefs.edit().putString(key,new JSONArray(items).toString()).apply();
    }

    void save(JSONObject item){
        if(!group.equals(item.optString("book_id")))throw new IllegalArgumentException("其他书籍的记录");
        String uid=item.optString("uid");
        int at=0,history=0;
        boolean recent="history".equals(item.optString("kind"));
        for(int i=items.size()-1;i>=0;i--){
            JSONObject old=items.get(i);
            if(uid.equals(old.optString("uid"))){
                items.remove(i);at=i;
            }else if(recent&&"history".equals(old.optString("kind"))&&old.optInt("pos")==item.optInt("pos")
                     &&old.optString("id").equals(item.optString("id")))items.remove(i);
        }
        items.add(recent?0:at,item);
        if(recent)for(Iterator<JSONObject> it=items.iterator();it.hasNext();)
            if("history".equals(it.next().optString("kind"))&&++history>50)it.remove();
        persist();
        if("highlight".equals(item.optString("kind")))indexHighlights();
    }

    void remove(JSONObject item){
        String uid=item.optString("uid");
        items.removeIf(old->uid.equals(old.optString("uid")));
        persist();
        if("highlight".equals(item.optString("kind")))indexHighlights();
    }

    private static int context(String text,int at,int len,String before,String after){
        int left=0,right=0;
        while(left<before.length()&&left<at&&before.charAt(before.length()-1-left)==text.charAt(at-1-left))left++;
        while(right<after.length()&&at+len+right<text.length()&&after.charAt(right)==text.charAt(at+len+right))right++;
        return left+right;
    }

    // Match context before distance, so an inserted copy cannot steal a highlight.
    private int locate(JSONObject item,int pos,String quote)throws IOException{
        String before=item.optString("prefix"),after=item.optString("suffix");
        if(pos>=0&&pos<=book.length-quote.length()){
            int a=Math.max(0,pos-before.length()),b=Math.min(book.length,pos+quote.length()+after.length());
            String exact=slice(a,b);
            if(exact.startsWith(quote,pos-a)&&context(exact,pos-a,quote.length(),before,after)==before.length()+after.length())return pos;
        }
        int center=Math.min(pos,book.length-1),chapterStart=0,chapterEnd=book.length;
        if(group.equals(id)&&item.has("chapterOffset")){
            int best=Integer.MAX_VALUE;
            for(Map.Entry<Integer,String> entry:book.toc.entrySet()){
                if(!entry.getValue().equals(item.optString("heading")))continue;
                int estimate=book.rows.get(entry.getKey()).start+item.optInt("chapterOffset");
                if(Math.abs(estimate-pos)<best){
                    best=Math.abs(estimate-pos);
                    int next=book.chapterIndex(entry.getKey())+1;
                    chapterStart=book.rows.get(entry.getKey()).start;
                    chapterEnd=next<book.chapters.length?book.rows.get(book.chapters[next]).start:book.length;
                    center=Math.min(estimate,chapterEnd-1);
                }
            }
        }
        // Bound synchronous work even for a single unbroken multi-megabyte chapter.
        int from=Math.max(chapterStart,center-16384),to=Math.min(book.length,Math.min(chapterEnd,center+16384)+quote.length());
        String window=slice(from,to);
        int best=-1,score=-1;
        for(int at=window.indexOf(quote);at>=0&&at+from<chapterEnd;at=window.indexOf(quote,at+1)){
            int s=context(window,at,quote.length(),before,after);
            if(s>score||s==score&&Math.abs(from+at-center)<Math.abs(best-center)){
                score=s;best=from+at;
            }
        }
        if(best>=0)return best;
        // A bookmark points at a line, not a fixed selection. An edit later on the
        // same line may truncate its preview without changing its start.
        if(item.optInt("end",pos)==pos){
            String sample=quote.substring(0,Math.min(16,quote.length()));
            int at=window.indexOf(sample);
            if(at>=0&&at+from<chapterEnd&&window.lastIndexOf(sample)==at)return from+at;
            if(before.length()>=12){
                at=window.indexOf(before);
                if(at>=0&&at+before.length()+from<chapterEnd&&at+before.length()<window.length()&&window.lastIndexOf(before)==at)return from+at+before.length();
            }
        }
        return item.optBoolean("legacy")&&book.find(pos)>=0?pos:-1;
    }

    int resolve(JSONObject item){
        if(!id.equals(item.optString("id"))||!group.equals(item.optString("book_id",group)))return -1;
        int pos=item.optInt("pos",-1);
        if(pos<0)return -1;
        String quote=item.optString("quote");
        if(quote.isEmpty())return book.find(pos)<0?-1:pos;
        try{
            int found=locate(item,pos,quote);
            if(found>=0&&found!=pos){
                item.put("pos",found).put("end",found+Math.max(0,item.optInt("end",pos)-pos))
                    .put("percent",100L*found/book.length).put("chapter_id",chapterId(book.find(found)));
                item.remove("geometry");item.remove("first");item.remove("top");
            }
            return found;
        }catch(IOException|JSONException failure){return -1;}
    }

    private void indexHighlights(){
        highlights.clear();
        for(JSONObject item:items){
            if(!"highlight".equals(item.optString("kind"))||!id.equals(item.optString("id")))continue;
            int start=resolve(item),end=item.optInt("end");
            if(start<0||end<=start||end>book.length)continue;
            int last=book.find(end-1);
            for(int i=book.find(start);i<=last;i++)highlights.computeIfAbsent(i,k->new ArrayList<>()).add(item);
        }
    }

    boolean hasHighlights(int row){return highlights.containsKey(row);}

    void paint(SpannableString text,int row){
        List<JSONObject> list=highlights.get(row);
        if(list==null)return;
        int start=book.rows.get(row).start;
        for(int i=list.size()-1;i>=0;i--){
            JSONObject item=list.get(i);
            int a=Math.max(0,item.optInt("pos")-start),b=Math.min(text.length(),item.optInt("end")-start);
            if(a<b)text.setSpan(new BackgroundColorSpan(item.optInt("color",0x66ffca28)),a,b,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }
}
