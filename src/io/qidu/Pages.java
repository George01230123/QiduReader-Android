// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.graphics.Canvas;
import android.text.Layout;
import android.view.*;
import android.widget.*;
import java.util.ArrayDeque;

/** Horizontal gestures over the reader's existing, virtualized rows. */
final class Pages extends ListView {
    private final ScrollGrip grip=new ScrollGrip(this);
    private final Main owner;
    private final int token;
    private final boolean paged;
    private final ArrayDeque<int[]> history=new ArrayDeque<>();
    private final ArrayDeque<int[]> forward=new ArrayDeque<>();
    private final View tail;
    private final android.util.LruCache<String,int[]> measured=new android.util.LruCache<>(48);
    private float startX,startY;
    private boolean multi,edge;
    final ReaderMotion motion;
    final PageTransition transition=new PageTransition();

    Pages(Main owner,int token,boolean paged){
        super(owner);this.owner=owner;this.token=token;this.paged=paged;
        // Allow a short final page to start at the top without pulling earlier lines back.
        motion=new ReaderMotion(owner,this,paged);
        tail=new View(owner);
        if(paged){
            tail.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addFooterView(tail,null,false);
        }
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        transition.clear();
        super.onSizeChanged(w,h,oldW,oldH);
        if(paged)tail.setMinimumHeight(h);
        if(owner.style!=null&&w>0){
            int pad=owner.side(w);
            if(pad!=getPaddingLeft())setPadding(pad,0,pad,0);
        }
    }
    @Override protected void onAttachedToWindow(){
        super.onAttachedToWindow();motion.schedule();
    }
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(focus){motion.touching=false;motion.schedule();}else motion.stopAuto();
    }
    @Override protected void onDetachedFromWindow(){
        motion.stopAuto();transition.clear();super.onDetachedFromWindow();
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        if(owner.epoch!=token||owner.locked)return true;
        if(!paged&&grip.touch(event,computeVerticalScrollRange(),computeVerticalScrollExtent(),computeVerticalScrollOffset())){
            motion.stopAuto();
            if(event.getActionMasked()==MotionEvent.ACTION_UP)post(owner::save);
            return true;
        }
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            startX=event.getX();startY=event.getY();multi=false;
            motion.touching=true;motion.stopAuto();
            int left=owner.dp(16),right=left;
            WindowInsets insets=getRootWindowInsets();
            if(android.os.Build.VERSION.SDK_INT>=29&&insets!=null){
                left=Math.max(left,insets.getSystemGestureInsets().left);
                right=Math.max(right,insets.getSystemGestureInsets().right);
            }
            edge=startX<left||startX>getWidth()-right;
            motion.edgeTouch=edge;
        }
        if(event.getPointerCount()>1)multi=true;
        owner.taps.onTouchEvent(event);
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            motion.touching=false;motion.schedule();
            if(action==MotionEvent.ACTION_CANCEL)motion.edgeTouch=false;
            if(action==MotionEvent.ACTION_UP&&!multi&&!edge)
                motion.swipe(event.getX()-startX,event.getY()-startY);
        }
        return paged||super.dispatchTouchEvent(event);
    }
    // Do not show the first half of a line at the foot of a page.
    int boundary(){
        int h=getHeight();
        for(int j=1;j<getChildCount();j++){
            View row=getChildAt(j);
            int index=getFirstVisiblePosition()+j;
            if(row!=tail&&row.getTop()>0&&owner.book.toc.containsKey(index))return row.getTop();
        }
        View v=getChildAt(getChildCount()-1);
        if(!(v instanceof TextView))return h;
        TextView text=(TextView)v;
        Layout layout=text.getLayout();
        if(layout==null)return h;
        int y=v.getTop()+text.getTotalPaddingTop();
        if(y>=h&&v.getTop()>0)return v.getTop();
        int i=layout.getLineForVertical(h-y-1);
        if(y+layout.getLineBottom(i)<=h)return h;
        int cut=y+layout.getLineTop(i);
        if(i==0&&v.getTop()>0)return v.getTop();
        return cut>0?cut:h;
    }
    @Override protected void dispatchDraw(Canvas canvas){
        if(owner.epoch!=token)return;
        transition.draw(this,canvas);
        if(!paged)grip.draw(canvas,computeVerticalScrollRange(),computeVerticalScrollExtent(),computeVerticalScrollOffset());
    }
    void content(Canvas canvas){
        if(!paged||getChildCount()==0){super.dispatchDraw(canvas);return;}
        int count=canvas.save();
        canvas.clipRect(0,0,getWidth(),boundary());
        super.dispatchDraw(canvas);canvas.restoreToCount(count);
    }
    void resetHistory(){transition.clear();history.clear();forward.clear();measured.evictAll();}
    void restore(int[] anchor){
        owner.locked=true;
        setSelectionFromTop(anchor[0],anchor[1]);
        getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
            public boolean onPreDraw(){
                getViewTreeObserver().removeOnPreDrawListener(this);
                if(owner.epoch==token&&getChildCount()>0){
                    owner.anchorIndex=getFirstVisiblePosition();owner.anchorTop=getChildAt(0).getTop();
                    owner.anchored=anchor[2]>=0;owner.locked=false;
                    if(owner.anchored)owner.offset=anchor[2];
                    owner.save();
                    owner.cache.warm(owner);
                }else if(owner.epoch==token)owner.locked=false;
                return true;
            }
        });
        requestLayout();
    }
    void turn(int direction){
        if(owner.epoch!=token||owner.locked||getChildCount()==0)return;
        int[] here={getFirstVisiblePosition(),getChildAt(0).getTop(),owner.current()};
        if(direction>0){
            int cut=boundary();
            if(forward.isEmpty()&&(tail.getParent()==this&&tail.getTop()<=cut||!canScrollVertically(1))){
                owner.pageEdge(1);return;
            }
            transition.capture(this,direction);
            if(history.size()>=64)history.removeFirst();
            history.addLast(here);
            if(!forward.isEmpty()){restore(forward.removeLast());return;}
            String key=here[0]+"/"+here[1]+"/"+getWidth()+"/"+getHeight()+"/"+cut;
            int[] cached=measured.get(key);
            if(cached!=null){restore(cached);return;}
            // At a row boundary ListView may retain a child with bottom == 0.
            // Anchor to the first row that actually contributes to the next page.
            int j=0;
            while(j<getChildCount()&&getChildAt(j).getBottom()<=cut)j++;
            int row=here[0]+j;
            if(row>=owner.book.rows.size()){history.removeLast();owner.pageEdge(1);return;}
            int top=j==getChildCount()?0:getChildAt(j).getTop()-cut;
            int[] target={row,top,-1};measured.put(key,target);restore(target);return;
        }else{
            if(history.isEmpty()&&!canScrollVertically(-1)){owner.pageEdge(-1);return;}
            transition.capture(this,direction);
            if(forward.size()>=64)forward.removeFirst();
            forward.addLast(here);
            if(!history.isEmpty()){restore(history.removeLast());return;}
            // Rebuild a preceding page from measured lines after restart or a jump.
            int distance=getHeight();
            scrollListBy(-distance);
            // Never let an older short chapter hide the one immediately before this page.
            for(int j=getChildCount()-1;j>0;j--){
                View child=getChildAt(j);
                int index=getFirstVisiblePosition()+j;
                if((index<here[0]||index==here[0]&&here[1]<0)&&owner.book.toc.containsKey(index)&&child.getTop()>0){
                    restore(new int[]{index,0,owner.book.rows.get(index).start});return;
                }
            }
            View first=getChildAt(0);
            if(first instanceof TextView){
                TextView text=(TextView)first;
                Layout layout=text.getLayout();
                int y=first.getTop()+text.getTotalPaddingTop();
                if(layout!=null&&y<0){
                    int i=layout.getLineForVertical(-y);
                    if(y+layout.getLineTop(i)<0)i++;
                    int skip=y+layout.getLineTop(i);
                    if(skip>0&&skip<distance)scrollListBy(skip);
                }
            }
        }
        owner.anchored=false;owner.save();owner.cache.warm(owner);invalidate();
    }
}