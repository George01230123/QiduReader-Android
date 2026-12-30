// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.app.AlertDialog;
import android.content.*;
import android.net.Uri;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import org.json.*;

/** One collection per book, shared across its cached chapters. */
final class ReaderNotes {
    private static final String[] KINDS={"bookmark","highlight","note"};
    private static final String[] LABELS={"书签","高亮","笔记"};
    private static final String[] COLORS={"金黄","薄荷","天蓝","粉红","淡紫"};
    static final int[] INKS={0x66ffba19,0x6640ba84,0x664598ff,0x66f55478,0x66b579ef};
    private final Main m;
    private String filter="",active="";
    private boolean newest=true;

    ReaderNotes(Main host){m=host;}

    private LinearLayout sheet(){
        m.closePanel();
        LinearLayout l=m.box(false);
        l.setGravity(Gravity.TOP);
        l.setPadding(m.dp(16),m.dp(8),m.dp(16),m.dp(10));
        return l;
    }
    private TextView brief(String value,int size,int color,int lines){
        TextView t=m.label(value,size,color);
        t.setMaxLines(lines);t.setEllipsize(TextUtils.TruncateAt.END);return t;
    }
    private EditText input(String hint,String value,int lines,int limit){
        EditText e=new EditText(m);e.setHint(hint);e.setTextColor(m.ink);e.setHintTextColor(m.muted);
        e.setTextSize(16);e.setSingleLine(lines==1);e.setMaxLines(lines);e.setMinHeight(m.dp(48));
        e.setText(value);e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(Math.max(limit,value.length()))});
        return e;
    }
    private void showPanel(LinearLayout l){
        m.showSheet(l,Math.round(m.getWindow().getDecorView().getHeight()*.82f));
    }
    private static String time(JSONObject item){
        long created=item.optLong("created");
        return created<=0?"时间未知":new SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.CHINA).format(new Date(created));
    }
    private static String location(JSONObject item){
        return item.optString("heading")+" · "+item.optInt("percent")+"%";
    }
    private static String details(JSONObject item){
        String tags=item.optString("tags");
        return item.optString("body")+(tags.isEmpty()?"":"   #"+tags);
    }
    ArrayList<JSONObject> matching(String kind,String query,boolean descending){
        String q=query.trim().toLowerCase(Locale.ROOT);
        ArrayList<JSONObject> found=new ArrayList<>();
        for(JSONObject item:m.records.items){
            if(!kind.equals(item.optString("kind")))continue;
            if(q.isEmpty()||(location(item)+" "+item.optString("name")+" "+item.optString("quote")+" "+
                details(item)).toLowerCase(Locale.ROOT).contains(q))found.add(item);
        }
        Comparator<JSONObject> byDate=Comparator.comparingLong(o->o.optLong("created"));
        found.sort(byDate.reversed());
        if(!descending)Collections.reverse(found);
        return found;
    }
    void show(String kind){
        if(!active.equals(kind)){filter="";active=kind;}
        if(m.panel==null)m.save();
        boolean notes="note".equals(kind),marks="bookmark".equals(kind);
        LinearLayout l=sheet(),tabs=m.box(true),bar=m.box(true);
        for(int i=0;i<KINDS.length;i++){
            String target=KINDS[i];
            TextView tab=m.action(LABELS[i],()->show(target));
            if(kind.equals(target)){m.round(tab,m.accent,16);tab.setTextColor(m.paper);}
            m.weight(tabs,tab);
        }
        tabs.addView(m.action("关闭",m::closePanel));l.addView(tabs);
        TextView count=brief("",13,m.muted,1);m.weight(bar,count);
        if(marks&&m.marks.find(m.offset)==null)
            bar.addView(m.action("添加当前页",()->{m.closePanel();m.marks.toggle();}));
        if(notes){
            bar.addView(m.action("新建",()->create("note",m.offset,m.offset,true)));
            bar.addView(m.action("导出",this::export));
        }
        bar.addView(m.action(newest?"最新优先":"最早优先",()->{newest=!newest;show(kind);}));
        for(int i=1;i<bar.getChildCount();i++)bar.getChildAt(i).setPadding(m.dp(6),0,m.dp(6),0);
        l.addView(bar);
        EditText search=input(notes?"搜索正文、标签或章节":"搜索摘录、备注或章节",filter,1,128);
        l.addView(search);
        ListView list=new ScrollGrip.Rows(m);list.setDivider(null);
        l.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        TextView empty=m.label("没有匹配记录",15,m.muted);l.addView(empty);list.setEmptyView(empty);
        ArrayList<JSONObject> found=new ArrayList<>();
        BaseAdapter adapter=new BaseAdapter(){
            public int getCount(){return found.size();}
            public JSONObject getItem(int i){return found.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){
                JSONObject item=getItem(i);
                LinearLayout row=m.box(true),content=m.box(false);
                content.setPadding(m.dp(8),m.dp(8),m.dp(6),m.dp(8));
                if(marks&&item==m.marks.find(m.offset))m.round(content,m.card,12);
                String name=item.optString("name");
                if(!name.isEmpty())content.addView(brief(name,16,m.ink,1));
                content.addView(brief(location(item),14,m.accent,2));
                if(!details(item).isEmpty())content.addView(brief(details(item),16,m.ink,3));
                if(!item.optString("quote").isEmpty()){
                    TextView quote=brief(item.optString("quote"),14,m.ink,2);
                    if("highlight".equals(kind))m.round(quote,item.optInt("color",INKS[0]),6);
                    content.addView(quote);
                }
                content.addView(brief(time(item),12,m.muted,1));
                content.setOnClickListener(v->{m.closePanel();m.jumpBookmark(item);});
                m.weight(row,content);
                LinearLayout actions=m.box(false);
                actions.addView(m.action("编辑",()->edit(item,true)));
                actions.addView(m.action("删除",()->confirm(item)));
                row.addView(actions);
                return row;
            }
        };
        list.setAdapter(adapter);
        Runnable update=()->{
            filter=search.getText().toString();
            found.clear();found.addAll(matching(kind,filter,newest));
            count.setText(found.size()+" · "+m.readerTitle());
            empty.setText(!filter.isEmpty()?"没有匹配记录":marks?"轻点阅读页左上角添加书签。":
                notes?"点击新建，或长按正文摘录为笔记。":"长按正文选取文字，再点击高亮。");
            adapter.notifyDataSetChanged();list.setSelection(0);
        };
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){update.run();}
            public void afterTextChanged(Editable s){}
        });
        update.run();showPanel(l);
    }
    private void confirm(JSONObject item){
        String kind=item.optString("kind");
        new AlertDialog.Builder(m).setTitle("删除这条"+LABELS[Arrays.asList(KINDS).indexOf(kind)]+"？")
            .setMessage(location(item)).setNegativeButton("取消",null).setPositiveButton("删除",(d,w)->{
                try{m.records.remove(item);refresh(kind);show(kind);}
                catch(Exception e){m.toast("删除失败，请重试");}
            }).show();
    }
    private void refresh(String kind){
        if("highlight".equals(kind))m.list.invalidateViews();
        if("bookmark".equals(kind))m.marks.refresh(m.offset);
    }
    private void create(String kind,int start,int end,boolean manage){
        try{
            JSONObject item=m.records.create(kind,start,end);
            if("highlight".equals(kind)){
                for(JSONObject existing:m.records.items){
                    if(kind.equals(existing.optString("kind"))&&m.id.equals(existing.optString("id"))
                        &&existing.optInt("pos")==start&&existing.optInt("end")==end){
                        edit(existing,manage);return;
                    }
                }
            }
            edit(item,manage);
        }catch(Exception e){m.toast("无法定位选中文字，请重新选择");}
    }
    private void edit(JSONObject item,boolean manage){
        String kind=item.optString("kind");
        boolean mark="bookmark".equals(kind),note="note".equals(kind);
        LinearLayout l=sheet(),head=m.box(true);
        Runnable done=()->{if(manage)show(kind);else m.closePanel();};
        head.addView(m.action("取消",done));
        m.weight(head,brief(mark?"编辑书签":note?"阅读笔记":"高亮和批注",17,m.ink,1));
        l.addView(head);
        ScrollView scroll=new ScrollGrip.Pane(m);LinearLayout fields=m.box(false);scroll.addView(fields);
        l.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        fields.addView(brief(location(item)+" · "+time(item),13,m.muted,2));
        EditText name=input("书签名称",item.optString("name"),1,80);
        EditText body=input(mark?"书签备注":note?"写下想法":"添加批注",item.optString("body"),8,16000);
        EditText tags=input("标签，用空格分隔",item.optString("tags"),1,200);
        TextView quote=m.label(item.optString("quote"),15,m.ink);
        quote.setTextIsSelectable(true);
        int[] color={item.optInt("color",INKS[0])};
        if(mark)fields.addView(name);
        if("highlight".equals(kind)){
            LinearLayout palette=m.box(true);
            for(int i=0;i<INKS.length;i++){
                int ink=INKS[i];
                TextView pick=m.action("●",()->{
                    color[0]=ink;m.round(quote,ink,6);markChoice(palette,ink);
                });
                pick.setContentDescription(COLORS[i]);pick.setTextColor(ink|0xff000000);
                pick.setTextSize(22);pick.setPadding(0,0,0,0);
                m.weight(palette,pick);
            }
            markChoice(palette,color[0]);fields.addView(palette);m.round(quote,color[0],6);
        }
        fields.addView(body);
        if(note)fields.addView(tags);
        if(quote.length()>0&&(!note||item.optInt("end")>item.optInt("pos")))fields.addView(quote);
        head.addView(m.action("保存",()->{
            String content=body.getText().toString().trim();
            if(note&&content.isEmpty()&&item.optInt("pos")==item.optInt("end")){
                body.setError("请填写笔记");return;
            }
            try{
                JSONObject copy=new JSONObject(item.toString()).put("body",content);
                if(mark)copy.put("name",name.getText().toString().trim());
                else if(note)copy.put("tags",tags.getText().toString().trim());
                else copy.put("color",color[0]);
                m.records.save(copy);refresh(kind);
                filter="";
                done.run();m.toast("已保存");
            }catch(Exception e){m.toast("保存失败，请检查可用空间");}
        }));
        showPanel(l);
    }
    private void markChoice(LinearLayout palette,int color){
        for(int i=0;i<palette.getChildCount();i++){
            TextView view=(TextView)palette.getChildAt(i);
            boolean chosen=INKS[i]==color;view.setSelected(chosen);
            view.setText(chosen?"◉":"●");m.round(view,chosen?m.card:m.paper,12);
        }
    }

    void select(TextView source,float x,float y){
        if(!(source.getTag() instanceof Integer)||source.length()==0)return;
        int row=(Integer)source.getTag();
        if(row<0||row>=m.book.rows.size())return;
        m.save();
        int base=m.book.rows.get(row).start;
        int index=Math.max(0,Math.min(source.length()-1,source.getOffsetForPosition(x,y)));
        // Keep the native selection handles within a bounded window of the same chapter.
        StringBuilder window=new StringBuilder(source.getText().toString());
        try{
            // Layout trims a final LF/CRLF, while the record coordinates include it.
            String raw=m.book.read(row);
            window.replace(0,window.length(),raw);
            for(int i=row+1;i<m.book.rows.size()&&i<=row+50;i++){
                Book.Row next=m.book.rows.get(i);
                if(next.image!=null||m.book.toc.containsKey(i)||window.length()+next.len>8192)break;
                window.append(m.book.read(i));
            }
        }catch(IOException ignored){/* The current rendered text is still selectable. */}
        String text=window.toString();
        TextView copy=new ReaderSelection(m,m.palette[3]);
        copy.setTextColor(m.ink);copy.setTextSize(m.size);copy.setTypeface(source.getTypeface());
        copy.setHighlightColor(m.palette[4]);copy.setTextIsSelectable(true);
        copy.setText(text,TextView.BufferType.SPANNABLE);copy.setPadding(0,m.dp(14),0,m.dp(18));
        LinearLayout l=sheet(),head=m.box(true),buttons=m.box(true);
        m.weight(head,m.label("拖动选择正文",15,m.muted));
        head.addView(m.action("完成",m::closePanel));l.addView(head);
        for(String op:new String[]{"高亮","笔记","复制","分享"}){
            TextView button=m.action(op,()->{
                int a=copy.getSelectionStart(),b=copy.getSelectionEnd();
                if(a<0||b<0||a==b){m.toast("请先选择文字");return;}
                int start=Math.min(a,b),end=Math.max(a,b);
                String quote=text.substring(start,end);
                if(quote.trim().isEmpty()){m.toast("请选择非空文字");return;}
                if("复制".equals(op)){
                    m.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("栖读",quote));
                    m.closePanel();
                }else if("分享".equals(op)){
                    try{
                        Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,quote);
                        m.startActivity(Intent.createChooser(send,"分享摘录"));
                    }catch(ActivityNotFoundException|SecurityException e){m.toast("无法打开分享面板");}
                }else create("高亮".equals(op)?"highlight":"note",base+start,base+end,false);
            });
            button.setPadding(0,0,0,0);m.weight(buttons,button);
        }
        l.addView(buttons);
        ScrollView scroll=new ScrollGrip.Pane(m);scroll.addView(copy);l.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        showPanel(l);
        copy.post(()->{
            copy.requestFocus();
            int begin=index>0&&Character.isLowSurrogate(text.charAt(index))?index-1:index;
            Selection.setSelection((Spannable)copy.getText(),begin,text.offsetByCodePoints(begin,1));
            if(copy.getLayout()!=null)scroll.scrollTo(0,Math.max(0,copy.getLayout().getLineTop(copy.getLayout().getLineForOffset(begin))-m.dp(40)));
        });
    }
    private void export(){
        if(matching("note","",true).isEmpty()){m.toast("本书还没有笔记");return;}
        Intent save=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("text/markdown").putExtra(Intent.EXTRA_TITLE,m.readerTitle().replaceAll("[\\p{Cntrl}/\\\\:*?\"<>|]","_")+"-笔记.md");
        try{m.startActivityForResult(save,87);}
        catch(ActivityNotFoundException|SecurityException e){m.toast("未找到文件保存工具");}
    }
    static String escape(String text){
        return text.replace("\r\n","\n").replace('\r','\n').replace("&","&amp;").replace("<","&lt;")
            .replace(">","&gt;").replace("\\","\\\\").replace("[","\\[").replace("]","\\]");
    }
    static void markdown(Writer out,String title,List<JSONObject> entries)throws IOException{
        out.write("# "+escape(title).replace('\n',' ')+" · 阅读笔记\n\n");
        for(JSONObject item:entries){
            out.write("## "+escape(location(item)).replace('\n',' ')+"\n\n"+time(item)+"\n\n");
            String tags=item.optString("tags");
            if(!tags.isEmpty())out.write("标签 · "+escape(tags)+"\n\n");
            if(item.optInt("end")>item.optInt("pos"))
                out.write("> "+escape(item.optString("quote")).replace("\n","\n> ")+"\n\n");
            out.write(escape(item.optString("body"))+"\n\n");
        }
    }
    void exportResult(Uri uri){
        if(uri==null||!"content".equals(uri.getScheme())){m.toast("保存地址无效");return;}
        ArrayList<JSONObject> entries=matching("note","",newest);
        String title=m.readerTitle();
        Main.io.execute(()->{
            try(Writer out=new BufferedWriter(new OutputStreamWriter(
                    m.getContentResolver().openOutputStream(uri,"wt"),StandardCharsets.UTF_8))){
                markdown(out,title,entries);
            }catch(Exception e){
                m.runOnUiThread(()->{if(!m.isDestroyed())m.toast("导出失败，请检查保存位置或可用空间");});return;
            }
            m.runOnUiThread(()->{if(!m.isDestroyed())m.toast("已导出 "+entries.size()+" 条笔记");});
        });
    }
}
