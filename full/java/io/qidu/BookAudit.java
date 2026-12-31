// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import io.qidu.Library.Catalog;

/** Audit the actual offline files, not the download queue counters. No chapter bodies in reports. */
final class BookAudit {
    final Library library;
    final Catalog book;
    final List<Integer> missing=new ArrayList<>(),damaged=new ArrayList<>();
    final Map<String,Integer> hashes=new HashMap<>();
    final List<String> issues=new ArrayList<>();
    int opened,numbered,verified,different,unconfirmed,duplicates,shortBodies,supplements;
    TocAudit toc;
    BookAudit(Library library,Catalog book){this.library=library;this.book=book;}

    static String normalize(String s){
        StringBuilder text=new StringBuilder(s.length());
        for(int i=0;i<s.length();i++){
            char ch=s.charAt(i);
            if(Character.isLetterOrDigit(ch))text.append(Character.toLowerCase(ch));
        }
        return text.toString();
    }
    // Compare ordered passages across both bodies. A shared banner or first paragraph is insufficient.
    static boolean agrees(String a,String b){
        if(a.length()<120||b.length()<120)return false;
        if(Math.min(a.length(),b.length())<0.76*Math.max(a.length(),b.length()))return false;
        return coverage(a,b)&&coverage(b,a);
    }
    // Diagnostic only. Do not treat containment or a shared preface as verification.
    static int overlap(String a,String b){
        if(a.length()<12)return 0;
        int hits=0;
        for(int i=0;i<100;i++){
            int p=(int)((a.length()-12L)*i/99);
            if(b.contains(a.substring(p,p+12)))hits++;
        }
        return hits;
    }
    private static boolean coverage(String a,String b){
        int cursor=0,total=0;
        for(int block=0;block<4;block++){
            int matched=0;
            for(int j=0;j<12;j++){
                int pos=(int)((a.length()-12L)*(block*12+j+.5)/48);
                int where=b.indexOf(a.substring(pos,pos+12),cursor);
                if(where>=0){matched++;cursor=where+1;}
            }
            if(matched<5)return false;
            total+=matched;
        }
        return total>=34;
    }
    final Map<Integer,String> corrections=new LinkedHashMap<>();
    final List<String> details=new ArrayList<>();
    static String local(File dir,String title)throws Exception{return local(dir,title,title);}
    static String local(File dir,String title,String original)throws Exception{
        return normalize(body(dir,title,original,null));
    }
    static String body(File dir,String title,String original,String[] first)throws Exception{
        Book opened=Book.open(dir);
        try{
            if(opened.length>170000||opened.rows.isEmpty())throw new IOException("章节索引异常");
            StringBuilder text=new StringBuilder();
            for(int i=0;i<opened.rows.size();i++)text.append(opened.read(i));
            String full=text.toString().trim();
            if(!full.startsWith(title.trim())&&full.startsWith(original.trim()))title=original;
            if(!full.startsWith(title.trim()))throw new IOException("缓存标题与目录不符");
            String body=full.substring(title.trim().length()).trim();
            if(first!=null)first[0]=firstLine(body);
            Source.validateChapter(title,body);
            return body;
        }finally{opened.close();}
    }
    static String stamp(String title,String text)throws Exception{return Library.key(title+"\n"+text);}
    static String evidence(File dir,String stamp){
        try{
            File f=new File(dir,"comparison");
            if(!f.isFile()||f.length()>1024)return "";
            String data=new String(new AtomicFile(f).readFully(),StandardCharsets.UTF_8);
            return data.startsWith(stamp+"\n")?data.substring(stamp.length()+1):"";
        }catch(IOException ignored){return "";}
    }
    static void record(File dir,String stamp,String result)throws IOException{
        if(!new File(dir,"index").isFile())return;
        AtomicFile file=new AtomicFile(new File(dir,"comparison"));
        FileOutputStream out=file.startWrite();
        try{out.write((stamp+"\n"+result).getBytes(StandardCharsets.UTF_8));file.finishWrite(out);}
        catch(IOException e){file.failWrite(out);throw e;}
    }
    void issue(int i,String why){
        if(issues.size()<250)issues.add((i+1)+" · "+book.name(i)+" · "+why);
    }
    static String firstLine(String body){
        String trimmed=body.replace('\u00a0',' ').replace('　',' ').trim();
        int end=trimmed.indexOf('\n');
        return (end<0?trimmed:trimmed.substring(0,end)).trim();
    }
    static void hideEmbeddedTitle(Book opened,String original,String corrected)throws IOException{
        if(opened.rows.size()<2||opened.rows.get(0).level==0||!opened.read(0).trim().equals(original))return;
        if(original.equals(opened.toc.get(0)))opened.toc.put(0,corrected);
        String raw=opened.read(1);
        int start=raw.indexOf('\n')+1;
        if(start<=0||start>=raw.length()||!firstLine(raw).equals(corrected))return;
        // Only the in-memory view changes. Offsets in all following text stay absolute.
        Book.Row row=opened.rows.get(1);
        row.start+=start;
        row.len-=start;
    }
    static boolean correction(String prev,String current,String next,String first){
        if(first==null||first.length()>48||!first.matches("^第[^章节回]{1,14}[章节回][:：].+")||
            !prev.equals(current)||!TocAudit.volume(current).isEmpty()||!TocAudit.volume(next).isEmpty())return false;
        int n=TocAudit.number(current);
        return n>0&&TocAudit.number(first)==n+1&&TocAudit.number(next)==n+2&&!TocAudit.subtitle(first).isEmpty();
    }
    static String original(Catalog c,int i){
        return c.rows.optJSONObject(i).optString("originalName",c.name(i));
    }
    final NumberReview numbering=new NumberReview();
    final Set<Integer> matchedRows=new HashSet<>();
    static String proofName(Catalog book,int i){
        return book.rows.optJSONObject(i).optString("numberOriginal",book.name(i));
    }
    Catalog corrected()throws Exception{return saveReview(false,false);}
    Catalog saveReview(boolean numbers,boolean undo)throws Exception{
        synchronized(library){
            if(library.load(book.id)!=book)throw new IOException("目录已更新，请重新核对");
            org.json.JSONArray rows=new org.json.JSONArray(book.rows.toString());
            if(numbers)numbering.apply(rows,undo);
            else for(Map.Entry<Integer,String> entry:corrections.entrySet()){
                int i=entry.getKey();
                rows.getJSONObject(i).put("originalName",book.name(i)).put("name",entry.getValue());
            }
            Catalog next=new Catalog(book.title,book.url,rows,book.sourceId,book.id)
                .metadata(book.cover,book.author).extendedMetadata(book.intro,book.latestChapter)
                .report(TocAudit.analyze(rows).summary());
            library.storeComplete(next);
            return next;
        }
    }
    final NoticeAudit notices=new NoticeAudit();
    BookAudit scan()throws Exception{
        for(int i=0;i<book.ids.size();i++){
            SourceFallback.checkCancelled();
            if(TocAudit.number(book.name(i))>0)continue;
            File dir=new File(library.root,book.ids.get(i));
            try{
                String raw=body(dir,book.name(i),original(book,i),null);
                if(evidence(dir,stamp(book.name(i),normalize(raw))).startsWith("diff:"))notices.add(i,raw);
            }catch(Exception ignored){/* main pass reports unreadable files */}
        }
        toc=TocAudit.analyze(book.rows);
        for(int i=0;i<book.ids.size();i++){
            SourceFallback.checkCancelled();
            String key=book.ids.get(i),title=book.name(i);
            boolean chapter=TocAudit.number(title)>0;
            if(chapter)numbered++;
            if(!library.cached(key)){missing.add(i);continue;}
            try{
                File dir=new File(library.root,key);
                String[] first={null};
                String text=normalize(body(dir,title,original(book,i),first));
                if(first[0].length()<48&&first[0].startsWith("第")&&TocAudit.number(first[0])>0&&TocAudit.number(first[0])!=TocAudit.number(title))
                    details.add((i+1)+" 内标题 "+TocAudit.number(first[0]));
                if(i>0&&i+1<book.ids.size()&&correction(book.name(i-1),title,book.name(i+1),first[0]))
                    corrections.put(i,first[0]);
                if(!library.cachedHost(key).equals(book.host))details.add((i+1)+" 备用 "+library.cachedHost(key));
                if(text.length()>15000){
                    int unique=0;
                    Set<String> pieces=new HashSet<>();
                    for(int j=0;j+24<=text.length();j+=24)if(pieces.add(text.substring(j,j+24)))unique++;
                    details.add((i+1)+" 长文分块去重 "+unique+"/"+(text.length()/24));
                }
                if(text.isEmpty())throw new IOException("正文为空");
                opened++;
                if(!library.cachedHost(key).equals(book.host))supplements++;
                Integer earlier=hashes.putIfAbsent(Library.key(text),i);
                if(earlier!=null){duplicates++;issue(i,"正文与目录第 "+(earlier+1)+" 条重复");}
                if(chapter&&text.length()<300){shortBodies++;issue(i,"正文偏短，需核对");}
                String proof=evidence(dir,stamp(proofName(book,i),text));
                if(TocAudit.updateNotice(title))details.add((i+1)+" 更新通知 "+text.length()+" "+Library.key(text).substring(4,16));
                if(proof.startsWith("ok:")&&chapter)matchedRows.add(i);
                if(!proof.startsWith("ok:")||toc.abnormal.contains(i))details.add((i+1)+" 字符 "+text.length()+" "+proof);
                if(proof.startsWith("ok:")){verified++;if(chapter)notices.find(i,text);}
                else if(proof.startsWith("diff:")){different++;issue(i,"与 "+proof.substring(5)+" 正文差异较大");}
                else if(chapter){unconfirmed++;issue(i,"暂无独立站点佐证");}
            }catch(Exception e){damaged.add(i);issue(i,"缓存损坏、标题不符或正文异常");}
        }
        numbering.inspect(book,matchedRows);
        notices.finish(this);
        return this;
    }
    String summary(){
        return "可打开 "+opened+" / "+book.ids.size()+" 条 · 未缓存 "+missing.size()+" · 无法读取 "+damaged.size()
            +"\n有章号 "+numbered+" · 其他条目 "+(book.ids.size()-numbered)+" · 备用来源 "+supplements
            +"\n正文重复 "+duplicates+" · 短章 "+shortBodies+" · 跨站相符 "+verified+" · 差异 "+different+" · 编号章节待核 "+unconfirmed
            +"\n"+toc.summary();
    }
}
