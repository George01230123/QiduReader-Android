// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.graphics.Canvas;
import android.text.Layout;
import android.view.*;
import android.widget.*;
import java.util.ArrayDeque;

/** Horizontal gestures over the reader's existing, virtualized rows. */
final class Pages extends ListView {
    private final Main owner;
    private final int token;
    private final boolean paged;
    private final ArrayDeque<int[]> history=new ArrayDeque<>();
    private float startX,startY;
    private boolean multi;

    Pages(Main owner,int token,boolean paged){
        super(owner);this.owner=owner;this.token=token;this.paged=paged;
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        if(owner.epoch!=token||owner.locked)return true;
        if(!paged){
            owner.taps.onTouchEvent(event);
            return super.dispatchTouchEvent(event);
        }
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            startX=event.getX();startY=event.getY();multi=false;
        }
        if(event.getPointerCount()>1)multi=true;
        owner.taps.onTouchEvent(event);
        if(action==MotionEvent.ACTION_UP&&!multi){
            float dx=event.getX()-startX,dy=event.getY()-startY;
            if(Math.abs(dx)>owner.dp(36)&&Math.abs(dx)>Math.abs(dy)*1.4f)turn(dx<0?1:-1);
        }
        return true;
    }
    // Do not show the first half of a line at the foot of a page.
    int boundary(){
        int h=getHeight();
        if(!canScrollVertically(1))return h;
        View v=getChildAt(getChildCount()-1);
        if(!(v instanceof TextView))return h;
        TextView text=(TextView)v;
        Layout layout=text.getLayout();
        if(layout==null)return h;
        int y=v.getTop()+text.getTotalPaddingTop();
        if(y>=h)return h;
        int i=layout.getLineForVertical(h-y-1);
        if(y+layout.getLineBottom(i)<=h)return h;
        int cut=y+layout.getLineTop(i);
        return cut>h/3?cut:h;
    }
    @Override protected void dispatchDraw(Canvas canvas){
        if(!paged||getChildCount()==0){super.dispatchDraw(canvas);return;}
        int count=canvas.save();
        canvas.clipRect(0,0,getWidth(),boundary());
        super.dispatchDraw(canvas);canvas.restoreToCount(count);
    }
    void turn(int direction){
        if(owner.epoch!=token||owner.locked||getChildCount()==0)return;
        if(!canScrollVertically(direction)){owner.pageEdge(direction);return;}
        if(direction>0){
            if(history.size()==64)history.removeFirst();
            history.addLast(new int[]{getFirstVisiblePosition(),getChildAt(0).getTop(),owner.current()});
            scrollListBy(boundary());
        }else if(!history.isEmpty()){
            int[] anchor=history.removeLast();
            owner.locked=true;
            setSelectionFromTop(anchor[0],anchor[1]);
            getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
                public boolean onPreDraw(){
                    getViewTreeObserver().removeOnPreDrawListener(this);
                    if(owner.epoch==token&&getChildCount()>0){
                        owner.anchorIndex=getFirstVisiblePosition();owner.anchorTop=getChildAt(0).getTop();
                        owner.anchored=true;owner.locked=false;owner.offset=anchor[2];owner.save();
                    }else if(owner.epoch==token)owner.locked=false;
                    return true;
                }
            });
            requestLayout();return;
        }else{
            // After a cold start there is no previous viewport. Leave overlap.
            int line=Math.round(owner.size*getResources().getDisplayMetrics().scaledDensity*owner.spacing/100f);
            scrollListBy(-Math.max(getHeight()/2,getHeight()-line));
            View first=getChildAt(0);
            if(first instanceof TextView){
                TextView text=(TextView)first;
                Layout layout=text.getLayout();
                int y=first.getTop()+text.getTotalPaddingTop();
                if(layout!=null&&y<0)scrollListBy(y+layout.getLineTop(layout.getLineForVertical(-y)));
            }
        }
        owner.anchored=false;owner.save();invalidate();
    }
}
