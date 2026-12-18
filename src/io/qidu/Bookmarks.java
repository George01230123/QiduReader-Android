// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import android.text.TextUtils;
import java.util.*;
import org.json.*;

final class Bookmarks {
    final Main m;
    final String key;
    final ArrayList<JSONObject> items=new ArrayList<>();
    final Ribbon ribbon;
    FrameLayout noticeHost;
    Bookmarks(Main main){
        m=main;
        key=m.bookmarkGroup()+"bookmarks";
        try{
            JSONArray saved=new JSONArray(m.prefs.getString(key,"[]"));
            for(int i=0;i<saved.length();i++)items.add(saved.getJSONObject(i));
        }catch(JSONException ignored){}
        ribbon=new Ribbon();
    }
    final class Ribbon extends View {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path shape=new Path();
        boolean marked;
        Ribbon(){
            super(m);setOnClickListener(v->toggle());
            setContentDescription("添加书签");
        }
        @Override protected void onDraw(Canvas canvas){
            float w=getWidth()*.69f,h=m.dp(21),left=(getWidth()-w)/2;
            float y=m.dp(3);
            shape.reset();shape.moveTo(left,y);shape.lineTo(left+w,y);shape.lineTo(left+w,y+h);
            shape.lineTo(left+w/2,y+h*.74f);shape.lineTo(left,y+h);shape.close();
            paint.setColor(marked?(m.night?0xfff2ad82:0xffb54f31):m.muted);
            paint.setStyle(marked?Paint.Style.FILL:Paint.Style.STROKE);
            paint.setStrokeWidth(m.dp(1));paint.setStrokeJoin(Paint.Join.ROUND);
            canvas.drawPath(shape,paint);
        }
    }
    String geometry(View reader){
        return reader.getWidth()+"/"+reader.getHeight()+"/"+m.size+"/"+m.margin+"/"+m.spacing+"/"+m.getResources().getConfiguration().fontScale;
    }
    JSONObject find(int position){
        for(JSONObject mark:items)if(mark.optString("id").equals(m.id)&&mark.optInt("pos",-1)==position)return mark;
        return null;
    }
    void refresh(int position){
        boolean active=find(position)!=null;
        if(active!=ribbon.marked){
            ribbon.marked=active;ribbon.setContentDescription(active?"已加书签，点按管理":"添加书签");ribbon.invalidate();
        }
    }
    void persist(){
        m.prefs.edit().putString(key,new JSONArray(items).toString()).apply();
        refresh(m.current());
    }
    void toggle(){
        if(m.locked||m.moving||m.list==null||m.list.getChildCount()==0)return;
        int position=m.current(),row=m.book.find(position);
        if(row<0)return;
        if(find(position)!=null){show();return;}
        try{
            String text=m.book.read(row);
            int begin=Math.min(position-m.book.rows.get(row).start,text.length());
            String quote=text.substring(begin,Math.min(text.length(),begin+65)).replaceAll("\\s+"," ").trim();
            if(quote.length()<24&&row+1<m.book.rows.size()&&m.book.rows.get(row+1).image==null){
                String next=m.book.read(row+1);
                quote=quote+"  "+next.substring(0,Math.min(56,next.length())).replaceAll("\\s+"," ").trim();
            }
            String heading=m.chapter(row);
            if(m.book.chapterIndex(row)<0)heading=m.prefs.getString(m.id+"name",heading);
            int first=m.list.getFirstVisiblePosition();
            JSONObject mark=new JSONObject().put("id",m.id).put("pos",position)
                .put("first",m.book.rows.get(first).start).put("top",m.list.getChildAt(0).getTop())
                .put("geometry",geometry(m.list)).put("heading",heading).put("quote",quote)
                .put("percent",100L*position/m.book.length);
            items.add(0,mark);persist();notice("已添加本页书签 · "+heading);
        }catch(Exception e){m.toast("未能添加书签");}
    }
    void notice(String text){
        if(noticeHost==null){m.toast(text);return;}
        FrameLayout host=noticeHost;
        TextView bubble=m.label(text,20,Color.WHITE);
        bubble.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);
        bubble.setGravity(Gravity.CENTER);
        bubble.setPadding(m.dp(20),m.dp(12),m.dp(20),m.dp(12));
        m.round(bubble,m.accent,18);bubble.setElevation(m.dp(6));
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER);
        lp.setMargins(m.dp(24),0,m.dp(24),0);
        host.addView(bubble,lp);bubble.announceForAccessibility(text);
        bubble.postDelayed(()->{if(bubble.getParent()==host)host.removeView(bubble);},2800);
    }
    void show(){
        m.closePanel();
        LinearLayout l=m.box(false);l.setPadding(m.dp(16),m.dp(8),m.dp(16),m.dp(12));
        l.setGravity(Gravity.TOP);
        LinearLayout head=m.box(true);l.addView(head);
        m.weight(head,m.label("书签 · "+items.size(),18,m.ink));
        head.addView(m.action("关闭",m::closePanel));
        if(items.isEmpty()){
            l.addView(m.label("轻点阅读页左上角的书签，记住这一屏。",15,m.muted));
            l.addView(m.action("添加当前页",()->{m.closePanel();toggle();}));
            m.showSheet(l,-2);return;
        }
        JSONObject active=find(m.current());
        ListView rows=new ListView(m);rows.setDivider(null);
        rows.setAdapter(new BaseAdapter(){
            public int getCount(){return items.size();}
            public JSONObject getItem(int i){return items.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){
                JSONObject mark=getItem(i);
                LinearLayout line=m.box(true),excerpt=m.box(false);
                excerpt.setPadding(m.dp(10),m.dp(10),m.dp(6),m.dp(10));
                boolean here=mark==active;
                if(here)m.round(line,m.card,12);
                TextView h=m.label((here?"当前 · ":"")+mark.optString("heading")+"  "+mark.optInt("percent")+"%",15,m.accent);
                h.setMaxLines(2);h.setEllipsize(TextUtils.TruncateAt.END);excerpt.addView(h);
                TextView text=m.label(mark.optString("quote"),14,m.ink);
                text.setMaxLines(2);text.setEllipsize(TextUtils.TruncateAt.END);excerpt.addView(text);
                m.weight(line,excerpt);
                excerpt.setOnClickListener(v->{m.closePanel();m.jumpBookmark(mark);});
                line.addView(m.action("删除",()->new android.app.AlertDialog.Builder(m)
                    .setTitle("删除这条书签？").setMessage(mark.optString("quote"))
                    .setNegativeButton("取消",null).setPositiveButton("删除",(d,w)->{
                        items.remove(mark);persist();show();
                    }).show()));
                return line;
            }
        });
        l.addView(rows,new LinearLayout.LayoutParams(-1,0,1));
        m.showSheet(l,(int)(m.page.getHeight()*.72f));
    }
}