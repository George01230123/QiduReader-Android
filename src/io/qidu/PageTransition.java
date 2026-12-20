// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;

/** A single bounded snapshot of the old viewport. The new page stays live. */
final class PageTransition {
    private Bitmap old;
    private int direction,effect,duration;
    private long start;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final Path fold=new Path();
    private final Matrix transform=new Matrix();
    private final LinearGradient shadow=new LinearGradient(0,0,1,0,0x55000000,0x00000000,Shader.TileMode.CLAMP);
    private final LinearGradient curve=new LinearGradient(0,0,1,0,
        new int[]{0x66000000,0x22ffffff,0x00000000,0x33000000},null,Shader.TileMode.CLAMP);

    void clear(){old=null;start=0;}
    void capture(Pages p,int dir){
        start=0;
        int w=p.getWidth(),h=p.getHeight();
        Main m=p.motion.m;
        effect=p.motion.effect;
        if(effect<ReaderMotion.SLIDE||effect>ReaderMotion.FOLD||!ValueAnimator.areAnimatorsEnabled()||w<=0||h<=0)return;
        direction=dir;duration=ReaderMotion.duration(m);
        // Bound the bitmap on tablets. A software-incompatible illustration falls back to instant paging.
        float scale=Math.min(1f,(float)Math.sqrt(2600000d/w/h));
        int width=Math.max(1,Math.round(w*scale)),height=Math.max(1,Math.round(h*scale));
        try{
            if(old==null||old.getWidth()!=width||old.getHeight()!=height)
                old=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
            Canvas c=new Canvas(old);c.drawColor(m.paper);c.scale((float)width/w,(float)height/h);
            Drawable background=((View)p.getParent()).getBackground();
            if(background!=null){
                c.save();c.translate(-p.getLeft(),-p.getTop());background.draw(c);c.restore();
            }
            p.content(c);
            start=-1;
        }catch(OutOfMemoryError|RuntimeException unavailable){clear();}
    }
    void gradient(Canvas c,LinearGradient g,float x,float width,float h){
        transform.setScale(width,1);transform.postTranslate(x,0);g.setLocalMatrix(transform);
        paint.setShader(g);c.drawRect(Math.min(x,x+width),0,Math.max(x,x+width),h,paint);paint.setShader(null);
    }
    void draw(Pages p,Canvas c){
        if(start==0||old==null){p.content(c);return;}
        long now=SystemClock.uptimeMillis();if(start<0)start=now;
        float t=Math.min(1f,(now-start)/(float)duration);
        if(t>=1){start=0;p.content(c);return;}
        t=t*t*(3-2*t);
        float w=p.getWidth(),h=p.getHeight(),sign=direction;
        float edge=direction>0?w*(1-t):w*t;
        boolean slide=effect==ReaderMotion.SLIDE;
        float curl=effect==ReaderMotion.FOLD?Math.min(w*.22f,h*.20f)*4*t*(1-t):0;
        float slope=sign*curl*.30f;
        fold.reset();fold.moveTo(sign>0?0:w,0);fold.lineTo(edge+slope,0);
        fold.lineTo(edge-slope,h);fold.lineTo(sign>0?0:w,h);fold.close();

        c.save();c.clipOutPath(fold);
        if(slide)c.translate(sign*w*(1-t),0);
        p.content(c);c.restore();
        c.save();c.clipPath(fold);
        if(curl==0)c.translate(-sign*w*t,0);
        c.scale(w/old.getWidth(),h/old.getHeight());c.drawBitmap(old,0,0,paint);c.restore();

        c.save();c.translate(edge+slope,0);c.skew(-2*slope/h,0);
        gradient(c,shadow,0,sign*Math.min(w*.04f,24),h);
        if(curl>0){
            c.save();c.clipRect(Math.min(0,-sign*curl),0,Math.max(0,-sign*curl),h);
            c.drawColor(p.motion.m.paper);
            c.save();c.scale(-1,1);c.translate(-edge,0);
            c.scale(w/old.getWidth(),h/old.getHeight());
            paint.setAlpha(42);c.drawBitmap(old,0,0,paint);paint.setAlpha(255);c.restore();
            gradient(c,curve,-sign*curl,sign*curl,h);c.restore();
        }
        c.restore();p.postInvalidateOnAnimation();
    }
}
