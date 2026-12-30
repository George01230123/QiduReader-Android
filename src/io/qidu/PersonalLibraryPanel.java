// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.app.AlertDialog;
import android.graphics.Color;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Paginated personal-library view over the unified metadata index. */
final class PersonalLibraryPanel {
    final Main host;
    final PersonalLibrary library;
    final LinearLayout root,filters;
    final FrameLayout content;
    final EditText search;
    boolean grid;
    String reading="all",download="all",sort="updated",category="",tag="";
    PersonalLibraryPanel(Main h){
        host=h;library=h.personal;
        root=h.box(false);root.setPadding(h.dp(14),h.dp(8),h.dp(14),h.dp(10));
        LinearLayout head=h.box(true);h.weight(head,h.label("个人书库",20,h.ink));head.addView(h.action("关闭",h::closePanel));root.addView(head);
        search=field("搜索书名、作者或简介");root.addView(search);
        filters=h.box(true);root.addView(filters);
        content=new FrameLayout(h);root.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int c){}public void onTextChanged(CharSequence s,int a,int b,int c){refresh();}public void afterTextChanged(Editable e){}});
    }
    void show(){host.closePanel();buildFilters();refresh();host.showSheet(root,-1);}
    void buildFilters(){
        filters.removeAllViews();
        filters.addView(host.action("阅读",()->chooseReading()));
        filters.addView(host.action("下载",()->chooseDownload()));
        filters.addView(host.action("排序",()->chooseSort()));
        filters.addView(host.action("分类",()->chooseCategory()));
        filters.addView(host.action("标签",()->chooseTag()));
        filters.addView(host.action(grid?"列表":"网格",()->{grid=!grid;refresh();}));
    }
    void chooseReading(){
        String[] values={"all","unread","reading","finished"},labels={"全部","未阅读","正在阅读","已读完"};
        pick("阅读状态",values,labels,reading,v->{reading=v;buildFilters();refresh();});
    }
    void chooseDownload(){
        String[] values={"all","downloaded","undownloaded"},labels={"全部","已下载","未下载"};
        pick("下载状态",values,labels,download,v->{download=v;buildFilters();refresh();});
    }
    void chooseSort(){
        String[] values={"updated","added","read","title","author","progress"},labels={"最近更新","最近添加","最近阅读","书名","作者","阅读进度"};
        pick("排序方式",values,labels,sort,v->{sort=v;buildFilters();refresh();});
    }
    void chooseCategory(){
        ArrayList<String> values=new ArrayList<>();values.add("");values.addAll(library.names("categories"));
        String[] v=values.toArray(new String[0]),labels=v.clone();for(int i=0;i<labels.length;i++)if(labels[i].isEmpty())labels[i]="全部分类";
        pick("分类",v,labels,category,x->{category=x;buildFilters();refresh();});
    }
    void chooseTag(){
        ArrayList<String> values=new ArrayList<>();values.add("");values.addAll(library.names("tags"));
        String[] v=values.toArray(new String[0]),labels=v.clone();for(int i=0;i<labels.length;i++)if(labels[i].isEmpty())labels[i]="全部标签";
        pick("标签",v,labels,tag,x->{tag=x;buildFilters();refresh();});
    }
    interface Choice{void accept(String value);}
    void pick(String title,String[] values,String[] labels,String current,Choice done){
        int checked=0;for(int i=0;i<values.length;i++)if(values[i].equals(current))checked=i;
        new AlertDialog.Builder(host).setTitle(title).setSingleChoiceItems(labels,checked,(d,w)->{done.accept(values[w]);d.dismiss();}).show();
    }
    void refresh(){
        if(library==null)return;
        PersonalLibrary.Query q=new PersonalLibrary.Query();q.text=search.getText().toString();q.reading=reading;q.download=download;q.sort=sort;q.category=category;q.tags=tag.isEmpty()?Collections.emptyList():Collections.singletonList(tag);q.limit=200;
        List<PersonalLibrary.Entry> entries=library.query(q);
        content.removeAllViews();
        if(entries.isEmpty()){content.addView(host.label("没有匹配的书籍",16,host.muted),new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER));return;}
        if(grid){
            GridView view=new GridView(host);view.setNumColumns(2);view.setVerticalSpacing(host.dp(8));view.setHorizontalSpacing(host.dp(8));view.setPadding(0,host.dp(6),0,0);view.setAdapter(new Adapter(entries,true));
            content.addView(view);
        }else{
            ListView view=new ScrollGrip.Rows(host);view.setDivider(null);view.setAdapter(new Adapter(entries,false));content.addView(view);
        }
    }
    final class Adapter extends BaseAdapter{
        final List<PersonalLibrary.Entry> entries;final boolean compact;
        Adapter(List<PersonalLibrary.Entry> e,boolean c){entries=e;compact=c;}
        public int getCount(){return entries.size();}public PersonalLibrary.Entry getItem(int i){return entries.get(i);}public long getItemId(int i){return i;}
        public View getView(int i,View old,ViewGroup parent){
            PersonalLibrary.Entry e=getItem(i);LinearLayout card=host.box(false);card.setPadding(host.dp(10),host.dp(10),host.dp(10),host.dp(10));host.round(card,host.card,12);
            TextView cover=host.label(e.cover.isEmpty()?"暂无封面":"封面",13,host.muted);cover.setGravity(Gravity.CENTER);host.round(cover,host.night?0xff303b3b:0xffe9eee8,8);
            card.addView(cover,-1,host.dp(compact?78:64));
            TextView title=host.label(e.title.isEmpty()?"未命名":e.title,compact?16:17,host.ink);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);card.addView(title);
            String state=(e.kind.equals(PersonalLibrary.KIND_LOCAL)?"本地":"在线")+" · "+(e.progress==0?"未开始":e.progress>=10000?"已读完":(e.progress/100)+"%");
            if(e.favorite)state+=" · 收藏";
            if(e.total>0)state+=" · "+e.downloaded+"/"+e.total+" 章";
            TextView meta=host.label((e.author.isEmpty()?"":e.author+" · ")+state,12,host.muted);meta.setMaxLines(2);meta.setEllipsize(TextUtils.TruncateAt.END);card.addView(meta);
            card.setOnClickListener(v->host.openLibraryEntry(e));
            card.setOnLongClickListener(v->{showActions(e);return true;});
            return card;
        }
    }
    void showActions(PersonalLibrary.Entry e){
        String[] actions={e.favorite?"取消收藏":"收藏","编辑元数据","编辑分类和标签","删除书库索引"};
        new AlertDialog.Builder(host).setTitle(e.title).setItems(actions,(d,w)->{
            if(w==0){library.setFavorite(e.id,!e.favorite);refresh();}
            else if(w==1)editMetadata(e);
            else if(w==2)editLabels(e);
            else if(w==3)new AlertDialog.Builder(host).setTitle("仅移除书库索引？").setMessage("不会删除本地文件、在线缓存、进度或笔记。").setNegativeButton("取消",null).setPositiveButton("移除",(x,y)->{library.remove(e.id);refresh();}).show();
        }).show();
    }
    void editLabels(PersonalLibrary.Entry e){
        EditText categories=field("分类，使用逗号分隔");categories.setSingleLine(true);
        EditText tags=field("标签，使用逗号分隔");tags.setSingleLine(true);
        LinearLayout l=host.box(false);l.addView(categories);l.addView(tags);
        new AlertDialog.Builder(host).setTitle("编辑分类和标签").setView(l).setNegativeButton("取消",null).setPositiveButton("保存",(d,w)->{
            library.replaceCategories(e.id,split(categories.getText().toString()));
            library.replaceTags(e.id,split(tags.getText().toString()));refresh();
        }).show();
    }
    ArrayList<String> split(String text){
        ArrayList<String> out=new ArrayList<>();
        for(String item:text.split("[,，\\s]+"))if(!item.trim().isEmpty())out.add(item.trim());
        return out;
    }
    EditText field(String hint){
        EditText e=new EditText(host);e.setHint(hint);e.setTextColor(host.ink);e.setHintTextColor(host.muted);e.setSingleLine(true);e.setMinHeight(host.dp(50));return e;
    }
    void editMetadata(PersonalLibrary.Entry e){
        LinearLayout l=host.box(false);l.setPadding(host.dp(16),host.dp(10),host.dp(16),host.dp(10));
        EditText title=field("书名");title.setText(e.title);l.addView(title);
        EditText author=field("作者");author.setText(e.author);l.addView(author);
        EditText desc=field("简介");desc.setSingleLine(false);desc.setMaxLines(4);desc.setText(e.description);l.addView(desc);
        new AlertDialog.Builder(host).setTitle("编辑书籍信息").setView(l).setNegativeButton("取消",null).setPositiveButton("保存",(d,w)->{
            String newTitle=title.getText().toString().trim(),newAuthor=author.getText().toString().trim(),newDescription=desc.getText().toString();
            library.updateMetadata(e.id,newTitle,newAuthor,newDescription,null,null);
            host.applyLibraryMetadata(e,newTitle,newAuthor,newDescription);refresh();
        }).show();
    }
}
