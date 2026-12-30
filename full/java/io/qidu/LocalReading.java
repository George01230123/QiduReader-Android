// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;
import io.qidu.Library.Catalog;

/** Local-only views over the same files and reading positions used by the normal reader. */
final class LocalReading {
    private final FullMain app;
    private final Library library;
    private static final class Entry {
        final String id,title,host;
        final int count,total;
        Entry(Catalog c,int count){
            id=c.id;title=c.title;host=c.host;this.count=count;total=c.ids.size();
        }
    }
    LocalReading(FullMain app){this.app=app;library=app.library;}

    static List<Integer> available(Library library,Catalog c){
        List<Integer> rows=new ArrayList<>();
        for(int i=0;i<c.ids.size();i++){
            String key=c.ids.get(i);
            if(library.cached(key)&&new File(library.root,key+"/text").length()>0)rows.add(i);
        }
        return rows;
    }
    void show(){
        app.run("读取本地书架",()->{
            List<Entry> books=new ArrayList<>();
            for(String id:library.books()){
                Catalog c;
                try{c=library.load(id);}catch(Exception unavailable){continue;}
                int count=available(library,c).size();
                if(count>0)books.add(new Entry(c,count));
            }
            return books;
        },books->{
            LinearLayout panel=app.sheet("本地阅读");
            panel.addView(app.label("已下载与已缓存",16,app.accent));
            if(books.isEmpty())panel.addView(app.label("还没有下载的章节，可在在线书架打开目录选章下载。",14,app.muted));
            for(Entry e:books){
                LinearLayout row=app.box(true);
                app.weight(row,app.button(e.title,()->open(e,false)));
                row.addView(app.action("目录",()->open(e,true)));panel.addView(row);
                panel.addView(app.label("本地 "+e.count+" / "+e.total+" 章 · "+e.host,13,app.muted));
            }
            panel.addView(app.label("导入的 TXT / EPUB",16,app.accent));
            File[] files=app.root.listFiles(f->f.getName().length()==64&&new File(f,"index").isFile());
            if(files!=null){
                Arrays.sort(files,(a,b)->Long.compare(app.prefs.getLong(b.getName()+"time",0),app.prefs.getLong(a.getName()+"time",0)));
                for(File file:files){
                    String key=file.getName();
                    panel.addView(app.button(app.prefs.getString(key+"name","未命名"),()->{app.closePanel();app.open(key);}));
                }
            }
            panel.addView(app.button("＋  导入 TXT / EPUB",()->{app.closePanel();app.pick();}));
            app.displaySheet(panel);
        });
    }
    void open(Entry e,boolean directory){
        app.run("读取本地目录",()->library.load(e.id),c->showChapters(c,directory));
    }
    void showChapters(Catalog c,boolean directory){
        app.run("核对本地章节",()->available(library,c),rows->{
            if(rows.isEmpty()){app.toast("本地章节已移除");return;}
            int last=c.ids.indexOf(library.str("last:"+c.id));
            if(!directory){start(c,rows.contains(last)?last:rows.get(0));return;}
            LinearLayout panel=app.sheet(c.title);
            panel.addView(app.label("本地目录 · "+rows.size()+" / "+c.ids.size()+" 章",14,app.muted));
            ListView list=new ScrollGrip.Rows(app);
            list.setAdapter(new BaseAdapter(){
                public int getCount(){return rows.size();}
                public Object getItem(int i){return c.name(rows.get(i));}
                public long getItemId(int i){return rows.get(i);}
                public View getView(int i,View old,ViewGroup parent){
                    int index=rows.get(i);
                    TextView text=app.label((index==last?"在读  ":"")+c.name(index),16,index==last?app.accent:app.ink);
                    text.setMinHeight(app.dp(52));return text;
                }
            });
            list.setOnItemClickListener((p,v,i,id)->start(c,rows.get(i)));
            list.setSelection(Math.max(0,rows.indexOf(last)-2));
            panel.addView(list,new LinearLayout.LayoutParams(-1,0,1));app.showSheet(panel,-1);
        });
    }
    void start(Catalog c,int index){
        String key=c.ids.get(index);
        if(!library.cached(key)){app.toast("本章未下载，请在在线书架下载后再读");return;}
        app.localCatalog=c;
        if(key.equals(app.id)){app.closePanel();return;}
        app.startChapter(c,index,key);
    }
}
