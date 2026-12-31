// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.util.*;
import java.io.*;
import io.qidu.Library.Catalog;

/** Locate passages of a numbered chapter appended to a notice. Never edit the raw cache. */
final class NoticeAudit {
    static final int WIDTH=24;
    final Map<Long,Integer> windows=new HashMap<>();
    final Map<Integer,String> notices=new LinkedHashMap<>();
    final Map<Integer,String> proposals=new LinkedHashMap<>();
    final List<Integer> folded=new ArrayList<>();
    private int budget=250000;
    static long hash(String s,int start){
        long h=0;
        for(int p=start;p<start+WIDTH;p++)h=h*31+s.charAt(p);
        return h;
    }
    void add(int i,String raw){
        if(raw.length()>budget)return;
        budget-=raw.length();
        notices.put(i,raw);
        String s=BookAudit.normalize(raw);
        for(int p=0;p+WIDTH<=s.length();p+=WIDTH)windows.put(hash(s,p),-1);
    }
    void find(int index,String s){
        if(windows.isEmpty()||s.length()<WIDTH)return;
        long h=hash(s,0),power=1;
        for(int k=1;k<WIDTH;k++)power*=31;
        for(int p=0;;p++){
            if(windows.containsKey(h))windows.put(h,index);
            if(p+WIDTH>=s.length())break;
            h=(h-power*s.charAt(p))*31+s.charAt(p+WIDTH);
        }
    }
    void finish(BookAudit audit)throws Exception{
        Catalog book=audit.book;
        Library lib=audit.library;
        for(Map.Entry<Integer,String> e:notices.entrySet()){
            SourceFallback.checkCancelled();
            int i=e.getKey();
            String raw=e.getValue(),text=BookAudit.normalize(raw);
            Set<Integer> hits=new TreeSet<>();
            int count=0,total=text.length()/WIDTH;
            for(int p=0;p+WIDTH<=text.length();p+=WIDTH){
                int pos=windows.getOrDefault(hash(text,p),-1);
                if(pos>=0){count++;hits.add(pos+1);}
            }
            if(count>0)audit.details.add((i+1)+" 与编号章重合 "+count+"/"+total+" "+hits);
            if(count<8||hits.size()>40)continue;
            List<String> refs=new ArrayList<>();
            for(int pos:hits){
                int j=pos-1;
                File dir=new File(lib.root,book.ids.get(j));
                refs.add(BookAudit.local(dir,book.name(j),BookAudit.original(book,j)));
            }
            int cut=boundary(raw,refs);
            if(cut>0){
                String id=book.ids.get(i);
                String token=cut+":"+Library.key(raw);
                audit.details.add((i+1)+" 可折叠 "+cut+" 保留字符 "+BookAudit.normalize(raw.substring(0,cut)).length());
                if(token.equals(lib.db.getString("fold:"+id,"")))folded.add(i);
                else proposals.put(i,token);
            }
        }
    }
    static int boundary(String body,List<String> refs){
        int at=0;
        for(String line:body.split("\n",-1)){
            String s=BookAudit.normalize(line);
            if(at>0&&s.length()>=12){
                String tail=BookAudit.normalize(body.substring(at));
                if(tail.length()<200)break;
                boolean anchored=false;
                for(String ref:refs)if(ref.contains(tail.substring(0,60))){anchored=true;break;}
                if(anchored){
                    int matched=0;
                    for(int j=0;j<100;j++){
                        int p=(tail.length()-WIDTH)*j/99;
                        String part=tail.substring(p,p+WIDTH);
                        for(String ref:refs)if(ref.contains(part)){matched++;break;}
                    }
                    if(matched>=94&&BookAudit.normalize(body.substring(0,at)).length()>=12)return at;
                    return -1;
                }
            }
            at+=line.length()+1;
            if(at>4096)break;
        }
        return -1;
    }
    static void apply(Book b,String token,String title)throws Exception{
        if(token.isEmpty()||b.length>170000)return;
        StringBuilder all=new StringBuilder();
        for(int i=0;i<b.rows.size();i++)all.append(b.read(i));
        String raw=all.toString();
        if(!raw.startsWith(title))return;
        String body=raw.substring(title.length()).trim();
        int cut=Integer.parseInt(token.split(":")[0]);
        if(cut<=0||cut>=body.length()||!token.equals(cut+":"+Library.key(body)))return;
        int limit=raw.indexOf(body,title.length())+cut;
        int last=b.find(limit-1);
        if(last<0)return;
        b.rows.subList(last+1,b.rows.size()).clear();
        Book.Row row=b.rows.get(last);
        row.len=limit-row.start;
        b.length=limit;
        b.toc.keySet().removeIf(k->k>last);
        b.chapters=Book.tocRows(b.toc);
    }
}
