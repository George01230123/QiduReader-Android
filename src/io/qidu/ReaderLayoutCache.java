// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.text.*;
import android.graphics.text.LineBreaker;
import android.util.LruCache;
import android.widget.TextView;
import java.util.concurrent.*;

/** Per-viewport cache. A new generation prevents applying obsolete text metrics. */
final class ReaderLayoutCache {
    private final LruCache<Integer,CharSequence> chunks=new LruCache<Integer,CharSequence>(65536){
        @Override protected int sizeOf(Integer k,CharSequence value){return Math.max(128,value.length());}
    };
    private final LruCache<Integer,Layout> layouts=new LruCache<>(12);
    private volatile int generation;
    Layout layout(int row,int width){
        Layout layout=layouts.get(row);
        return layout!=null&&layout.getWidth()==width?layout:null;
    }
    private Book owner;
    private String signature="";
    private Future<?> future;
    private int scheduled=-1;
    private int measuredWidth;
    void reset(Book book,String key){
        if(owner==book&&signature.equals(key))return;
        clear();owner=book;signature=key;
    }
    synchronized void clear(){
        generation++;if(future!=null)future.cancel(false);
        layouts.evictAll();chunks.evictAll();scheduled=-1;owner=null;signature="";
    }
    private static CharSequence make(Book book,int i,int indent,int gap)throws Exception{
        String raw=book.read(i);
        boolean continuation=false;
        if(book.encoding!=null){
            if(raw.endsWith("\n"))raw=raw.substring(0,raw.length()-(raw.endsWith("\r\n")?2:1));
            if(i>0&&indent>0)continuation=!book.read(i-1).endsWith("\n");
        }
        return ReaderTypography.format(raw,continuation,indent,gap);
    }
    synchronized void width(int available){
        if(measuredWidth==available)return;
        measuredWidth=available;generation++;scheduled=-1;
        layouts.evictAll();chunks.evictAll();
    }
    CharSequence text(Book book,int i,int indent,int gap)throws Exception{
        CharSequence result=chunks.get(i);
        if(result!=null)return result;
        result=make(book,i,indent,gap);chunks.put(i,result);return result;
    }
    void warm(Main m){
        if(m.list==null||owner==null||m.locked)return;
        int end=m.list.getLastVisiblePosition()+1;
        if(end==scheduled)return;
        scheduled=end;
        if(future!=null)future.cancel(false);
        int token=++generation;
        Book b=owner;
        int width=m.contentWidth();
        TextView probe=new TextView(m);
        ReaderTypography.bind(m,probe,false,width);
        int indent=ReaderTypography.indent(m,probe,width),gap=m.dp(m.style.paragraph);
        TextPaint paint=new TextPaint(probe.getPaint());
        int available=Math.max(1,width-probe.getPaddingLeft());
        float spacing=probe.getLineSpacingExtra();
        Layout.Alignment align=m.style.align==1?Layout.Alignment.ALIGN_CENTER:Layout.Alignment.ALIGN_NORMAL;
        int justification=probe.getJustificationMode();
        int chapter=b.chapterIndex(Math.max(0,end-1));
        int next=chapter+1<b.chapters.length?b.chapters[chapter+1]:-1;
        int prev=chapter>0?b.chapters[chapter-1]:-1;
        future=Main.io.submit(()->{
            for(int i:new int[]{end,end+1,end+2,end+3,next,next<0?-1:next+1,prev,prev<0?-1:prev+1}){
                if(token!=generation)return;
                if(i<0||i>=b.rows.size()||chunks.get(i)!=null)continue;
                Book.Row r=b.rows.get(i);
                if(r.level>0||r.image!=null||r.marks!=null&&!r.marks.isEmpty())continue;
                try{
                    CharSequence ready=make(b,i,indent,gap);
                    StaticLayout layout=StaticLayout.Builder.obtain(ready,0,ready.length(),paint,available)
                        .setAlignment(align).setJustificationMode(justification)
                        .setBreakStrategy(LineBreaker.BREAK_STRATEGY_SIMPLE).setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                        .setLineSpacing(spacing,1f).setIncludePad(true).build();
                    synchronized(this){
                        if(token==generation){chunks.put(i,ready);layouts.put(i,layout);}
                    }
                }catch(Exception ignored){/* A foreground read reports any persistent error. */}
            }
        });
    }
}
