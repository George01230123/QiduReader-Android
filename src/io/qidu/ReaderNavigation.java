// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.*;
import java.text.DateFormat;
import java.util.*;
import org.json.JSONObject;

/** Character positions are independent of the current layout and viewport. */
final class ReaderNavigation {
    private final Main m;
    ReaderNavigation(Main host){m=host;}

    static boolean matches(String title,int ordinal,String query){
        if(query.isEmpty())return true;
        if(TextUtils.isDigitsOnly(query))return Integer.toString(ordinal).equals(query);
        return title.toLowerCase(Locale.ROOT).contains(query);
    }
    static int target(int length,double percent){
        if(length<1||!Double.isFinite(percent)||percent<0||percent>100)return -1;
        return Math.min(length-1,(int)Math.round(length*percent/100.0));
    }
    void remember(){
        if(m.book==null||m.records==null||m.locked||m.list==null)return;
        int pos=m.panel!=null&&m.panel.isShowing()?m.offset:m.current();
        if(m.book.find(pos)<0)return;
        try{
            m.records.save(m.records.create("history",pos,pos));
        }catch(Exception e){m.toast("未能保存历史位置");}
    }
    List<JSONObject> history(){
        List<JSONObject> out=new ArrayList<>();
        for(JSONObject item:m.records.items){
            if(!"history".equals(item.optString("kind")))continue;
            if(m.id.equals(item.optString("id"))&&m.offset==item.optInt("pos"))continue;
            out.add(item);
        }
        return out;
    }
    JSONObject previous(){
        List<JSONObject> list=history();
        return list.isEmpty()?null:list.get(0);
    }
    void returnToLast(){
        JSONObject item=previous();
        if(item!=null){m.closePanel();m.jumpBookmark(item);}
    }
    void jump(int pos){
        if(m.locked||m.book.find(pos)<0)return;
        // Never restore in the middle of a UTF-16 surrogate pair.
        int row=m.book.find(pos),inner=pos-m.book.rows.get(row).start;
        try{
            if(inner>0&&Character.isLowSurrogate(m.book.read(row).charAt(inner)))pos--;
        }catch(Exception e){m.toast("无法读取目标正文");return;}
        remember();m.footnote=false;m.back=m.panel==null?m.current():m.offset;m.closePanel();m.render(pos);
    }
    void show(){
        if(m.locked||m.book==null)return;
        m.save();m.closePanel();
        LinearLayout box=m.box(false);box.setPadding(m.dp(18),m.dp(8),m.dp(18),m.dp(16));
        box.setGravity(Gravity.TOP);
        LinearLayout head=m.box(true);box.addView(head);
        m.weight(head,m.label(m.onlineChapter()?"本章进度":"全书进度",18,m.ink));
        head.addView(m.action("关闭",m::closePanel));
        int length=m.book.length;
        TextView preview=m.label(m.chapter(m.book.find(m.offset)),14,m.muted);
        preview.setMaxLines(2);preview.setEllipsize(TextUtils.TruncateAt.END);box.addView(preview);
        SeekBar bar=new SeekBar(m);bar.setTag("progress-slider");bar.setMax(10000);bar.setContentDescription("拖动选择阅读进度");
        bar.setProgress((int)Math.round(m.offset*10000.0/length));box.addView(bar,-1,m.dp(44));
        LinearLayout line=m.box(true);box.addView(line);
        EditText input=new EditText(m);input.setTextColor(m.ink);input.setSingleLine();
        input.setContentDescription("阅读百分比");
        input.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setText(String.format(Locale.ROOT,"%.2f",bar.getProgress()/100.0));
        input.setSelectAllOnFocus(true);m.weight(line,input);
        line.addView(m.label("%",16,m.muted));
        line.addView(m.action("跳转",()->{
            double n;
            try{n=Double.parseDouble(input.getText().toString().trim().replace(',','.'));}
            catch(NumberFormatException ex){n=-1;}
            int pos=target(length,n);
            if(pos<0){input.setError("请输入 0 到 100");return;}
            jump(pos);
        }));
        if(m.onlineChapter()||m.book.chapters.length>0)line.addView(m.action("选章",m::toc));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
            public void onProgressChanged(SeekBar b,int n,boolean user){
                input.setText(String.format(Locale.ROOT,"%.2f",n/100.0));
                preview.setText(m.chapter(m.book.find(target(length,n/100.0))));
            }
        });
        List<JSONObject> list=history();
        LinearLayout recent=m.box(true);box.addView(recent);
        m.weight(recent,m.label("历史位置",16,m.ink));
        if(list.isEmpty())box.addView(m.label("跳转或离开阅读页后，会在这里保留原位置。",14,m.muted));
        else recent.addView(m.action("返回上次位置",this::returnToLast));
        DateFormat date=DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT);
        for(JSONObject entry:list){
            TextView v=m.label(entry.optString("heading")+" · "+entry.optInt("percent")+"%  "+
                date.format(new Date(entry.optLong("created")))+"\n"+entry.optString("quote").trim(),14,m.ink);
            v.setMaxLines(3);v.setEllipsize(TextUtils.TruncateAt.END);
            v.setPadding(m.dp(12),m.dp(10),m.dp(12),m.dp(10));m.round(v,m.card,12);
            v.setOnClickListener(view->{m.closePanel();m.jumpBookmark(entry);});
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=m.dp(8);box.addView(v,lp);
        }
        ScrollView wrap=new ScrollGrip.Pane(m);wrap.addView(box);m.showSheet(wrap,-2);
    }
}
