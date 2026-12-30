// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.widget.*;

/** Draw in viewport coordinates and claim only gestures starting on the right-hand grip or rail. */
final class ScrollGrip {
    private final View view;
    private final float dp;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private float top,length,travel,grab;
    private boolean held;

    ScrollGrip(View view){
        this.view=view;
        dp=view.getResources().getDisplayMetrics().density;
        view.setVerticalScrollBarEnabled(false);
    }
    private boolean measure(int range,int extent,int offset){
        float height=view.getHeight()-12*dp;
        if(height<48*dp||extent<=0||range<=extent||(!view.canScrollVertically(-1)&&!view.canScrollVertically(1)))return false;
        length=Math.min(height*.5f,Math.max(44*dp,Math.min(76*dp,height*extent/range)));
        travel=height-length;
        float fraction=clamp((float)offset/(range-extent));
        if(!view.canScrollVertically(-1))fraction=0;
        if(!view.canScrollVertically(1))fraction=1;
        top=6*dp+travel*fraction;
        return true;
    }
    static float clamp(float x){return Math.max(0,Math.min(1,x));}
    void draw(Canvas canvas,int range,int extent,int offset){
        if(!measure(range,extent,offset))return;
        int save=canvas.save();
        canvas.translate(view.getScrollX(),view.getScrollY());
        float right=view.getWidth()-4*dp,width=(held?10:7)*dp;
        paint.setColor(held?0x4575797B:0x1875797B);
        canvas.drawRoundRect(right-4*dp,6*dp,right-2*dp,view.getHeight()-6*dp,dp,dp,paint);
        paint.setColor(held?0xFF586567:0xCD888E90);
        canvas.drawRoundRect(right-width,top,right,top+length,width/2,width/2,paint);
        canvas.restoreToCount(save);
    }
    boolean touch(MotionEvent e,int range,int extent,int offset){
        float y=e.getY();
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            float edge=view.getWidth()-e.getX();
            held=false;
            if(edge>32*dp||!measure(range,extent,offset))return false;
            boolean thumb=y>=top-5*dp&&y<=top+length+5*dp;
            if(!thumb&&edge>12*dp)return false;
            held=true;
            view.getParent().requestDisallowInterceptTouchEvent(true);
            grab=thumb?y-top:length/2;
            view.invalidate();
            if(thumb)return true;
        }
        if(!held)return false;
        if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_UP){
            held=false;view.getParent().requestDisallowInterceptTouchEvent(false);view.invalidate();return true;
        }
        if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_MOVE){
            float fraction=clamp((y-grab-6*dp)/travel);
            if(view instanceof ListView){
                ListView list=(ListView)view;
                float index=fraction*Math.max(0,list.getCount()-extent/100f);
                int row=(int)index;
                float rowHeight=list.getHeight()*100f/extent;
                list.setSelectionFromTop(fraction==1?Math.max(0,list.getCount()-1):row,-Math.round((index-row)*rowHeight));
            }else view.scrollTo(0,Math.round(fraction*(range-extent)));
        }
        return true;
    }
    static final class Rows extends ListView {
        final ScrollGrip grip=new ScrollGrip(this);
        Rows(Context c){super(c);}
        @Override public boolean dispatchTouchEvent(MotionEvent e){
            return grip.touch(e,computeVerticalScrollRange(),computeVerticalScrollExtent(),computeVerticalScrollOffset())||super.dispatchTouchEvent(e);
        }
        @Override protected void dispatchDraw(Canvas canvas){
            super.dispatchDraw(canvas);
            grip.draw(canvas,computeVerticalScrollRange(),computeVerticalScrollExtent(),computeVerticalScrollOffset());
        }
    }
    static final class Pane extends ScrollView {
        final ScrollGrip grip=new ScrollGrip(this);
        Pane(Context c){super(c);}
        @Override public boolean dispatchTouchEvent(MotionEvent e){
            return grip.touch(e,computeVerticalScrollRange(),computeVerticalScrollExtent(),computeVerticalScrollOffset())||super.dispatchTouchEvent(e);
        }
        @Override protected void dispatchDraw(Canvas canvas){
            super.dispatchDraw(canvas);
            grip.draw(canvas,computeVerticalScrollRange(),computeVerticalScrollExtent(),computeVerticalScrollOffset());
        }
    }
}
