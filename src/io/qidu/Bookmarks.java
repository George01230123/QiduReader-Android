// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import org.json.*;

final class Bookmarks {
    final Main m;
    final Ribbon ribbon;
    FrameLayout noticeHost;
    Bookmarks(Main main){
        m=main;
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
            float w=m.dp(15),h=m.dp(20),left=(getWidth()-w)/2;
            float y=(getHeight()-h)/2;
            shape.reset();shape.moveTo(left,y);shape.lineTo(left+w,y);shape.lineTo(left+w,y+h);
            shape.lineTo(left+w/2,y+h*.74f);shape.lineTo(left,y+h);shape.close();
            paint.setColor(marked?(m.night?0xfff2ad82:0xffb54f31):m.muted);
            paint.setStyle(marked?Paint.Style.FILL:Paint.Style.STROKE);
            paint.setStrokeWidth(m.getResources().getDisplayMetrics().density*1.6f);paint.setStrokeJoin(Paint.Join.ROUND);
            canvas.drawPath(shape,paint);
        }
    }
    String geometry(View reader){
        return reader.getWidth()+"/"+reader.getHeight()+"/"+m.style.geometry()+"/"+m.mode()+"/"+m.getResources().getConfiguration().fontScale;
    }
    JSONObject find(int position){
        if(m.records==null)return null;
        for(JSONObject mark:m.records.items)if("bookmark".equals(mark.optString("kind"))&&mark.optString("id").equals(m.id)&&mark.optInt("pos",-1)==position)return mark;
        return null;
    }
    void refresh(int position){
        boolean active=find(position)!=null;
        if(active!=ribbon.marked){
            ribbon.marked=active;ribbon.setContentDescription(active?"已加书签，点按管理":"添加书签");ribbon.invalidate();
        }
    }
    void toggle(){
        if(m.locked||m.moving||m.list==null||m.list.getChildCount()==0)return;
        int position=m.current(),row=m.book.find(position);
        if(row<0)return;
        if(find(position)!=null){show();return;}
        try{
            int first=m.list.getFirstVisiblePosition();
            JSONObject mark=m.records.create("bookmark",position,position)
                .put("first",m.book.rows.get(first).start).put("top",m.list.getChildAt(0).getTop())
                .put("geometry",geometry(m.list));
            m.records.save(mark);refresh(position);notice("已添加本页书签 · "+mark.optString("heading"));
        }catch(Exception e){m.toast("未能添加书签");}
    }
    void notice(String text){
        if(noticeHost==null){m.toast(text);return;}
        FrameLayout host=noticeHost;
        TextView bubble=m.label(text,20,m.paper);
        bubble.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);
        bubble.setGravity(Gravity.CENTER);
        bubble.setPadding(m.dp(20),m.dp(12),m.dp(20),m.dp(12));
        m.round(bubble,m.accent,18);bubble.setElevation(m.dp(6));
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER);
        lp.setMargins(m.dp(24),0,m.dp(24),0);
        host.addView(bubble,lp);bubble.announceForAccessibility(text);
        bubble.postDelayed(()->{if(bubble.getParent()==host)host.removeView(bubble);},2800);
    }
    void show(){m.notes.show("bookmark");}
}
