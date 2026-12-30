// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.text.Spanned;
import android.text.style.ClickableSpan;
import android.view.*;
import android.widget.*;

/** Reader-specific controls. A stale detector may still receive a confirmed tap. */
final class ReaderMotion extends GestureDetector.SimpleOnGestureListener {
    static final int SCROLL=1, STILL=2, SLIDE=3, COVER=4, FOLD=5, AUTO=6;
    static final String[] modes={"","上下滚动","左右翻页","左右滑动","覆盖翻页","仿真翻页","自动滚动"};
    static final String[] gestures={"左侧轻点","中央轻点","右侧轻点","双击","长按","音量键","横向滑动","分页时纵向滑动","屏幕边缘轻点"};
    static final String[] actions={"关闭","上一页","下一页","菜单","添加书签","目录","选取文字"};
    static final String[] directions={"关闭","正常","反向"};
    static final int[] defaults={1,3,2,0,6,0,1,0,0};
    static final String prefix="gesture.";
    final Main m;
    final Pages pages;
    final boolean paged;
    final int effect;
    boolean stop,consumed,paused,touching,edgeTouch;
    float pending;
    long lastTick;

    ReaderMotion(Main owner,Pages list,boolean paging){
        m=owner;pages=list;paged=paging;effect=choice(m);
    }
    static int choice(Main m){
        int n=m.prefs.getInt("readingMode",STILL);
        return n>=1&&n<modes.length?n:STILL;
    }
    static int setting(Main m,int i){
        int n=m.prefs.getInt(prefix+i,defaults[i]);
        boolean directionsList=i>=5&&i<=7;
        return n>=0&&n<(directionsList?directions:actions).length?n:defaults[i];
    }
    GestureDetector detector(){
        GestureDetector d=new GestureDetector(m,this);
        if(setting(m,3)==0)d.setOnDoubleTapListener(null);
        return d;
    }
    boolean ready(){
        return m.list==pages&&m.book!=null&&!m.locked&&!m.busy&&
            (m.panel==null||!m.panel.isShowing())&&!m.isDestroyed();
    }
    @Override public boolean onDown(MotionEvent e){
        stop=m.moving;consumed=false;return true;
    }
    @Override public void onLongPress(MotionEvent e){
        consumed=true;
        if(ready()&&!stop&&!m.moving)perform(setting(m,4),e);
    }
    @Override public boolean onSingleTapUp(MotionEvent e){
        return setting(m,3)==0&&single(e);
    }
    @Override public boolean onSingleTapConfirmed(MotionEvent e){return single(e);}
    @Override public boolean onDoubleTapEvent(MotionEvent e){
        consumed=true;
        if(e.getActionMasked()==MotionEvent.ACTION_UP&&ready()&&!stop)perform(setting(m,3),e);
        return true;
    }
    TextView at(MotionEvent e){
        if(paged&&e.getY()>=pages.boundary())return null;
        int row=pages.pointToPosition((int)e.getX(),(int)e.getY());
        if(row<0||row>=m.book.rows.size())return null;
        View v=pages.getChildAt(row-pages.getFirstVisiblePosition());
        return v instanceof TextView?(TextView)v:null;
    }
    boolean single(MotionEvent e){
        if(stop||!ready())return false;
        if(edgeTouch){
            perform(setting(m,8),e);
            edgeTouch=false;
            return true;
        }
        TextView tv=at(e);
        if(tv!=null&&tv.getText() instanceof Spanned){
            int pos=tv.getOffsetForPosition(e.getX()-tv.getLeft(),e.getY()-tv.getTop());
            if(pos>=0){
                ClickableSpan[] links=((Spanned)tv.getText()).getSpans(pos,pos,ClickableSpan.class);
                if(links.length>0){
                    if(paged)links[0].onClick(tv);
                    return false; // In scrolling mode LinkMovementMethod owns links.
                }
            }
        }
        boolean legacy=!paged&&!m.prefs.contains(prefix+0)&&!m.prefs.contains(prefix+1)&&!m.prefs.contains(prefix+2);
        float part=legacy?e.getY()/pages.getHeight():e.getX()/pages.getWidth();
        perform(setting(m,part<.32f?0:part>.68f?2:1),e);
        return true;
    }
    void perform(int action,MotionEvent e){
        switch(action){
            case 1:case 2: advance(action==1?-1:1);break;
            case 3:m.menu();break;
            case 4:m.marks.toggle();break;
            case 5:m.save();m.toc();break;
            case 6:
                TextView tv=at(e);
                if(tv!=null)m.selectText(tv,e.getX()-tv.getLeft(),e.getY()-tv.getTop());
                break;
        }
    }
    void swipe(float dx,float dy){
        if(consumed||!ready())return;
        boolean vertical=Math.abs(dy)>Math.abs(dx);
        if(vertical&&!paged)return;
        float delta=vertical?dy:dx;
        int dir=setting(m,vertical?7:6);
        if(dir!=0&&Math.abs(delta)>Math.max(m.dp(36),1.4f*Math.abs(vertical?dx:dy)))
            advance((delta<0?1:-1)*(dir==1?1:-1));
    }
    void advance(int direction){
        if(paged){pages.turn(direction);return;}
        if(!pages.canScrollVertically(direction)){m.pageEdge(direction);return;}
        int line=Math.round(m.size*m.getResources().getDisplayMetrics().scaledDensity*m.spacing/100f);
        pages.smoothScrollBy(direction*Math.max(pages.getHeight()/2,pages.getHeight()-line*3/2),duration(m));
    }
    boolean volume(KeyEvent key){
        int code=key.getKeyCode(),dir=setting(m,5);
        if(dir==0||m.list!=pages||m.book==null||m.busy||m.panel!=null||!pages.hasWindowFocus()||
            code!=KeyEvent.KEYCODE_VOLUME_UP&&code!=KeyEvent.KEYCODE_VOLUME_DOWN)return false;
        if(ready()&&key.getAction()==KeyEvent.ACTION_DOWN&&key.getRepeatCount()==0)
            advance((code==KeyEvent.KEYCODE_VOLUME_DOWN?1:-1)*(dir==1?1:-1));
        return true;
    }

    // Integrate sub-pixel distance rather than tying reading speed to the refresh rate.
    final Runnable tick=this::step;
    void schedule(){
        if(effect!=AUTO)return;
        pages.removeCallbacks(tick);lastTick=0;
        boolean run=!paused&&!touching&&pages.hasWindowFocus()&&pages.isAttachedToWindow();
        pages.setKeepScreenOn(run);
        if(run)pages.postOnAnimation(tick);
    }
    void stopAuto(){
        pages.removeCallbacks(tick);pages.setKeepScreenOn(false);lastTick=0;
    }
    void step(){
        if(paused||touching||!pages.hasWindowFocus()||pages!=m.list||m.isDestroyed()){stopAuto();return;}
        long now=SystemClock.uptimeMillis();
        if(ready()&&!m.moving&&pages.getChildCount()>0){
            if(!pages.canScrollVertically(1)){
                paused=true;stopAuto();m.save();m.toast("已到当前正文末尾");return;
            }
            if(lastTick!=0)pending+=Math.min(80,now-lastTick)*m.dp(speed(m))/1000f;
            int delta=(int)pending;
            if(delta>0){
                pages.scrollListBy(delta);pending-=delta;
                if(now-m.last>1500)m.save();
            }
        }
        lastTick=now;pages.postOnAnimation(tick);
    }
    static int speed(Main m){return Math.min(120,Math.max(5,m.prefs.getInt("scrollSpeed",28)));}
    static int duration(Main m){return Math.min(600,Math.max(100,m.prefs.getInt("turnDuration",230)));}
    static void slider(Main m,LinearLayout l,String title,String key,int min,int max,int value,String unit){
        TextView caption=m.label(title+"   "+value+unit,14,m.muted);l.addView(caption);
        SeekBar bar=new SeekBar(m);bar.setMax(max-min);bar.setProgress(value-min);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int n,boolean user){caption.setText(title+"   "+(n+min)+unit);}
            public void onStartTrackingTouch(SeekBar s){}
            public void onStopTrackingTouch(SeekBar s){m.prefs.edit().putInt(key,min+s.getProgress()).apply();}
        });
        l.addView(bar,-1,m.dp(40));
    }
    static void choices(Main m,LinearLayout l){
        RadioGroup group=new RadioGroup(m);
        for(int i:new int[]{SCROLL,STILL,SLIDE,COVER,FOLD,AUTO}){
            RadioButton item=new RadioButton(m);item.setId(View.generateViewId());
            item.setText(modes[i]);item.setTextColor(m.ink);item.setTextSize(16);
            item.setButtonTintList(android.content.res.ColorStateList.valueOf(m.accent));
            item.setMinHeight(m.dp(44));item.setTag(i);group.addView(item);
            if(choice(m)==i)group.check(item.getId());
        }
        group.setOnCheckedChangeListener((g,k)->{
            if(k<0)return;
            int choice=(int)g.findViewById(k).getTag();
            m.prefs.edit().putInt("readingMode",choice).apply();
            if(m.book!=null){int pos=m.current();m.closePanel();m.render(pos);}
        });
        l.addView(group);
        if(m.list instanceof Pages&&choice(m)==AUTO){
            ReaderMotion motion=((Pages)m.list).motion;
            l.addView(m.action(motion.paused?"继续自动滚动":"暂停自动滚动",()->{
                motion.paused=!motion.paused;m.closePanel();motion.schedule();
            }));
        }
        l.addView(m.label("左右翻页不带动画。自动滚动会在当前正文末尾停止。",13,m.muted));
        slider(m,l,"翻页动画时长","turnDuration",100,600,duration(m)," ms");
        slider(m,l,"自动滚动速度","scrollSpeed",5,120,speed(m)," dp/秒");
        l.addView(m.action("手势与音量键",()->configure(m)));
    }
    static void configure(Main m){
        m.closePanel();LinearLayout l=m.box(false);l.setPadding(m.dp(18),m.dp(10),m.dp(18),m.dp(12));
        LinearLayout head=m.box(true);m.weight(head,m.label("手势与音量键",18,m.ink));
        head.addView(m.action("完成",m::closePanel));l.addView(head);
        l.addView(m.label("滚动模式默认按上中下轻点。自定义任一点击区后，所有模式按左中右轻点。启用双击会稍等再执行单击。",13,m.muted));
        for(int i=0;i<gestures.length;i++){
            final int key=i;
            String[] options=i>=5&&i<=7?directions:actions;
            LinearLayout row=m.box(true);l.addView(row);m.weight(row,m.label(gestures[i],15,m.ink));
            TextView button=m.label(options[setting(m,i)],16,m.accent);
            button.setGravity(Gravity.CENTER);button.setMinHeight(m.dp(48));button.setMinWidth(m.dp(94));
            button.setOnClickListener(v->new AlertDialog.Builder(m).setTitle(gestures[key])
                .setSingleChoiceItems(options,setting(m,key),(d,n)->{
                    m.prefs.edit().putInt(prefix+key,n).apply();
                    button.setText(options[n]);d.dismiss();
                    if(key==3&&m.list instanceof Pages)m.taps=((Pages)m.list).motion.detector();
                }).show());
            row.addView(button);
        }
        l.addView(m.label("正常方向为左滑、上滑或音量减前进。系统返回手势优先。",13,m.muted));
        l.addView(m.action("恢复默认手势",()->{
            SharedPreferences.Editor edit=m.prefs.edit();
            for(int i=0;i<gestures.length;i++)edit.remove(prefix+i);
            edit.apply();if(m.list instanceof Pages)m.taps=((Pages)m.list).motion.detector();
            configure(m);
        }));
        ScrollView wrap=new ScrollGrip.Pane(m);wrap.addView(l);m.showSheet(wrap,-2);
    }
}
