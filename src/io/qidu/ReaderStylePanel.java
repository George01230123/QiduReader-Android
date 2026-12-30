// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.os.Build;
import android.text.InputFilter;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/** One panel per reading session. Changes apply immediately to the current settings scope. */
final class ReaderStylePanel {
    private static final String[] TABS={"字体","排版","页面","主题","方案"};
    private final Main host;
    private final String key;
    private final LinearLayout preview,controls,tabs;
    private final ScrollView scroll;
    private int accent,ink,muted,card,paper;
    private LinearLayout header;
    private Dialog dialog;
    private int tab;

    ReaderStylePanel(Main host){
        this.host=host;
        key=host.bookmarkGroup();
        palette();
        preview=host.box(false);controls=host.box(false);tabs=host.box(true);
        scroll=new ScrollGrip.Pane(host);
        scroll.addView(controls);
    }

    private void palette(){
        paper=host.paper;accent=host.accent;ink=host.night?0xfff1f5f6:0xff202c2b;muted=host.muted;card=host.night?0xff304146:0xffe1eee8;
    }
    void showThemes(){tab=3;show();}
    void show(){
        host.closePanel();
        LinearLayout sheet=host.box(false);
        int pad=host.dp(14);
        sheet.setPadding(pad,0,pad,host.dp(8));
        header=host.box(true);
        TextView title=host.label("阅读设置",18,ink);
        title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);
        host.weight(header,title);
        header.addView(button("恢复默认",this::reset));
        header.addView(button("完成",host::closePanel));
        sheet.addView(header);
        sheet.addView(tabs);


        int height=host.getWindow().getDecorView().getHeight();
        if(height==0)height=host.getResources().getDisplayMetrics().heightPixels;
        int width=host.getResources().getDisplayMetrics().widthPixels;
        boolean wide=width>=host.dp(600)&&width>height;
        boolean compact=height<host.dp(540);
        ScrollView sample=new ScrollGrip.Pane(host);
        sample.addView(preview);
        sample.setContentDescription("排版预览，可滚动");
        sample.setClipToOutline(true);
        sample.setOutlineProvider(new android.view.ViewOutlineProvider(){
            @Override public void getOutline(View view,android.graphics.Outline out){
                out.setRoundRect(0,0,view.getWidth(),view.getHeight(),host.dp(12));
            }
        });
        sample.setFillViewport(true);
        sample.setVerticalScrollBarEnabled(true);
        if(wide){
            LinearLayout body=host.box(true);
            body.addView(sample,new LinearLayout.LayoutParams(0,-1,2f));
            body.addView(scroll,new LinearLayout.LayoutParams(0,-1,3f));
            sheet.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        }else{
            sample.setVisibility(height<host.dp(350)?View.GONE:View.VISIBLE);
            sheet.addView(sample,-1,host.dp(compact?74:110));
            sheet.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        }
        section(0);
        drawSample();
        preview.addOnLayoutChangeListener((v,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom)->{
            if(right-left>0&&right-left!=oldRight-oldLeft)v.post(()->{
                if(dialog!=null&&host.panel==dialog&&dialog.isShowing())drawSample();
            });
        });
        int extent=Math.min(host.dp(560),Math.round(height*(compact?.94f:.76f)));
        host.showSheet(sheet,extent);
        refreshPaper();
        dialog=host.panel;
        dialog.getWindow().setDimAmount(.06f);
        host.panelRefresh=this::syncTheme;
        dialog.setOnDismissListener(d->{
            if(host.book!=null&&host.list!=null&&key!=null&&key.equals(host.bookmarkGroup())&&!host.isDestroyed()&&!host.laidOut.equals(host.style.geometry())){
                host.layoutHandler.removeCallbacks(host.reflow);
                host.reflow.run();
            }
            if(host.panel==d)host.panel=null;
            if(host.panel==null)host.panelRefresh=null;
        });
    }
    private void refreshPaper(){
        if(host.panel==null)return;
        int base=host.night?0xff1c2429:0xfffaf9f5;
        host.panel.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(base));
    }
    private void syncTheme(){
        if(dialog!=host.panel||dialog==null)return;
        if(paper==host.paper)return;
        palette();
        refreshPaper();
        for(int i=0;i<header.getChildCount();i++)((TextView)header.getChildAt(i)).setTextColor(i==0?ink:accent);
        section(tab);
        drawSample();
    }

    private TextView button(String label,Runnable run){
        TextView v=host.action(label,run);
        v.setPadding(host.dp(5),0,host.dp(5),0);
        v.setTextSize(14);v.setTextColor(accent);
        v.setSingleLine();v.setMinHeight(host.dp(44));v.setEllipsize(TextUtils.TruncateAt.END);
        return v;
    }
    private void drawSample(){
        preview.removeAllViews();
        host.preview(preview);
    }
    private final Runnable sampleUpdate=this::drawSample;
    private void changed(){
        if(dialog==null||host.panel!=dialog||!dialog.isShowing())return;
        host.styleChanged();
        preview.removeCallbacks(sampleUpdate);preview.postOnAnimation(sampleUpdate);
    }
    private void apply(ReaderStyle style){
        host.style=style;
        changed();
        section(tab);
    }
    private void reset(){
        confirm("恢复默认排版？",host.settings.independent(key)?"仅恢复本书，已保存方案不变。":"恢复全局排版，独立设置与已保存方案不变。",
            "恢复",()->apply(new ReaderStyle()));
    }
    private void confirm(String title,String message,String action,Runnable accept){
        new AlertDialog.Builder(host).setTitle(title).setMessage(message).setNegativeButton("取消",null)
            .setPositiveButton(action,(d,i)->accept.run()).show();
    }

    private void section(int index){
        tab=index;
        tabs.removeAllViews();controls.removeAllViews();
        for(int i=0;i<TABS.length;i++){
            int n=i;
            TextView option=button(TABS[i],()->section(n));
            option.setSelected(index==i);
            option.setTextColor(index==i?accent:muted);
            if(index==i)host.round(option,card,14);
            host.weight(tabs,option);
        }
        ReaderStyle s=host.style;
        switch(index){
            case 0:
                TextView face=button("选择字体 · "+host.fonts.name(s.font)+"  ›",()->host.fonts.show(s.font,font->{
                    if(host.style!=s||host.panel!=dialog)return;
                    s.font=font;changed();section(0);
                }));
                controls.addView(face);
                slider("字号",12,48,1,s.size,n->n+" sp",n->s.size=n);
                slider("行距",100,250,5,s.line,ReaderStylePanel::ratio,n->s.line=n);
                if(Build.VERSION.SDK_INT>=28)slider("字重",100,900,100,s.weight,String::valueOf,n->s.weight=n);
                else choices("字重",new String[]{"常规","粗体"},s.weight>=600?1:0,n->s.weight=n==0?400:700);
                slider("字间距",-5,30,1,s.letter,n->ratio(n)+" em",n->s.letter=n);
                break;
            case 1:
                choices("正文对齐",new String[]{"左对齐","居中","两端对齐"},s.align,n->s.align=n);
                slider("段间距",0,40,1,s.paragraph,n->n+" dp",n->s.paragraph=n);
                slider("首行缩进",0,4,1,s.indent,n->n+" 字",n->s.indent=n);
                slider("段落缩进",0,4,1,s.inset,n->n+" 字",n->s.inset=n);
                slider("标题字号",14,52,1,s.titleSize,n->n+" sp",n->s.titleSize=n);
                choices("标题对齐",new String[]{"左对齐","居中","右对齐"},s.titleAlign,n->s.titleAlign=n);
                break;
            case 2:
                slider("左右边距",0,64,1,s.margin,n->n+" dp",n->s.margin=n);
                slider("上下边距",0,80,1,s.vertical,n->n+" dp",n->s.vertical=n);
                slider("页面宽度",50,100,1,s.width,n->n+"%",n->s.width=n);
                break;
            case 3:host.themes.controls(controls,s,this::changed);break;
            case 4:profiles();break;
        }
        scroll.scrollTo(0,0);
    }
    private static String ratio(int n){return String.format(Locale.ROOT,"%.2f",n/100f);}
    private void slider(String label,int min,int max,int step,int initial,IntFunction<String> format,IntConsumer write){
        LinearLayout row=host.box(true);
        TextView name=host.label(label,14,ink);
        row.addView(name,host.dp(62),-2);
        SeekBar bar=new SeekBar(host);
        bar.setMax((max-min)/step);
        bar.setProgress((initial-min)/step);
        bar.setThumbTintList(ColorStateList.valueOf(accent));
        bar.setProgressTintList(ColorStateList.valueOf(accent));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(muted));
        bar.setContentDescription(label);
        TextView value=host.label(format.apply(initial),12,muted);
        value.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        TextView less=button("−",()->bar.incrementProgressBy(-1));
        TextView more=button("＋",()->bar.incrementProgressBy(1));
        less.setContentDescription("减小"+label);more.setContentDescription("增大"+label);
        row.addView(less,host.dp(36),-2);
        row.addView(bar,new LinearLayout.LayoutParams(0,host.dp(48),1));
        row.addView(more,host.dp(36),-2);
        row.addView(value,host.dp(62),-2);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar view){}
            public void onStopTrackingTouch(SeekBar view){}
            public void onProgressChanged(SeekBar view,int position,boolean user){
                int next=min+position*step;
                value.setText(format.apply(next));
                write.accept(next);changed();
            }
        });
        controls.addView(row);
    }

    private void choices(String label,String[] values,int selected,IntConsumer write){
        controls.addView(host.label(label,13,muted));
        LinearLayout row=host.box(true);
        controls.addView(row);
        for(int i=0;i<values.length;i++){
            int n=i;
            TextView option=button(values[i],()->{
                write.accept(n);
                highlight(row,n);changed();
            });
            host.weight(row,option);
        }
        highlight(row,selected);
    }
    private void highlight(LinearLayout row,int selected){
        for(int i=0;i<row.getChildCount();i++){
            TextView option=(TextView)row.getChildAt(i);
            option.setSelected(i==selected);
            if(i==selected)host.round(option,card,12);else option.setBackground(null);
        }
    }
    private void profiles(){
        boolean independent=host.settings.independent(key);
        Switch scope=new Switch(host);
        scope.setMinHeight(host.dp(48));scope.setTextColor(ink);scope.setTextSize(15);
        scope.setText("仅应用于本书");scope.setChecked(independent);
        scope.setEnabled(key!=null);
        scope.setOnClickListener(v->{
            boolean on=scope.isChecked();
            if(on){
                host.settings.independent(key,true,host.style);
                section(tab);
            }else{
                scope.setChecked(true);
                confirm("恢复使用全局设置？","本书独立排版将被移除。可先将当前排版另存为个人方案。","恢复",()->{
                    host.settings.independent(key,false,host.style);
                    apply(host.settings.load(key));
                });
            }
        });
        controls.addView(scope);
        controls.addView(host.label(independent?"后续调整只影响本书。":"后续调整会应用到所有未设置独立排版的书。",13,muted));
        TextView save=button("保存为个人方案",this::saveProfile);
        host.round(save,card,12);controls.addView(save);
        List<String> names=host.settings.profiles();
        for(String name:names){
            LinearLayout row=host.box(true);
            TextView load=button(name,()->apply(host.settings.profile(name)));
            load.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            host.weight(row,load);
            TextView remove=button("删除",()->confirm("删除排版方案？",name,"删除",()->{
                host.settings.deleteProfile(name);section(tab);
            }));
            remove.setContentDescription("删除方案 "+name);
            row.addView(remove);controls.addView(row);
        }
    }
    private void saveProfile(){
        EditText name=new EditText(host);
        name.setSingleLine(true);name.setHint("方案名称");
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(32)});
        AlertDialog prompt=new AlertDialog.Builder(host).setTitle("保存当前排版").setView(name)
            .setNegativeButton("取消",null).setPositiveButton("保存",null).create();
        prompt.show();
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String key=name.getText().toString().trim();
            if(key.isEmpty()){name.setError("请输入方案名称");return;}
            Runnable save=()->{
                host.settings.saveProfile(key,host.style);
                prompt.dismiss();section(tab);
            };
            if(host.settings.profiles().contains(key))confirm("覆盖已有方案？",key,"覆盖",save);
            else save.run();
        });
    }
}
