// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.text.InputFilter;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

/** Theme changes do not invalidate text geometry. Images live only in private app storage. */
final class ReaderThemes {
    static final int PHOTO=84, IMPORT=85, EXPORT=86;
    static final String[] IDS={"white","parchment","green","paper","black","night","blue","custom"};
    private static final String[] LABELS={"纯白","羊皮纸","护眼绿","米黄","OLED 黑","深灰","深空蓝","自定义"};
    private static final int[][] COLORS={
        {0xffffffff,0xff242424,0xff194e42},{0xffe8d6b5,0xff443629,0xff633913},
        {0xffcce8cf,0xff243d2d,0xff174831},{0xfff7f3e9,0xff282f2b,0xff225f50},
        {0xff000000,0xffc8c8c8,0xffa0ceba},{0xff1c2122,0xffd6d7cd,0xff9cd6bc},
        {0xff101a2c,0xffcad6e8,0xffaec8f6}
    };
    private static final String[] FIELDS={"paper","ink","title","selection","highlight"};
    private static final int IMAGE_LIMIT=2*1024*1024;
    private final Main host;
    private final SharedPreferences saved;
    private final File folder;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final WeakHashMap<View,String> requests=new WeakHashMap<>();
    private final Set<String> decoding=new HashSet<>();
    private Bitmap cached;
    private String cachedKey="";
    private ReaderStyle pending,observed;
    private Runnable notifyPicker,refresh;
    private boolean registered,closed;
    private String observedTheme;
    ReaderThemes(Main host){
        this.host=host;
        saved=host.getSharedPreferences("reader.themes",0);
        folder=new File(host.getFilesDir(),"backgrounds");
    }
    static String resolve(ReaderStyle s,boolean systemNight,int hour){
        boolean schedule=s.dayHour<s.nightHour?hour<s.dayHour||hour>=s.nightHour:
            hour>=s.nightHour&&hour<s.dayHour;
        if("system".equals(s.auto)||"time".equals(s.auto)){
            boolean dark="system".equals(s.auto)?systemNight:schedule;
            boolean nightStyle=Color.luminance(palette(s,s.theme)[0])<.35;
            if(dark!=nightStyle)return dark?"night":"paper";
        }
        return s.theme;
    }
    private String resolved(ReaderStyle s){
        return resolve(s,(host.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)
            ==Configuration.UI_MODE_NIGHT_YES,Calendar.getInstance().get(Calendar.HOUR_OF_DAY));
    }
    static int[] palette(ReaderStyle s,String id){
        int i=Arrays.asList(IDS).indexOf(id);
        if(i<0)i=3;
        int[] c=i==7?new int[]{s.paper,s.ink,s.title}:COLORS[i];
        boolean dark=Color.luminance(c[0])<.35;
        int accent=dark?0xff9cd6bc:0xff225f50;
        int selection=i==7?s.selection:dark?0xff112525:0xffffffff;
        int highlight=i==7?s.highlight:dark?0xffa2dbc4:0xff337362;
        return new int[]{c[0],c[1],c[2],selection,highlight,accent,
            dark?0xffa7ada9:0xff646d65,dark?0xff2a3132:0xffeee9dc};
    }
    int[] colors(ReaderStyle s){return palette(s,resolved(s));}
    private final BroadcastReceiver clock=new BroadcastReceiver(){
        public void onReceive(Context c,Intent event){update();}
    };
    void update(){
        if(observed==null||refresh==null)return;
        String id=resolved(observed);
        if(id.equals(observedTheme))return;
        observedTheme=id;refresh.run();
    }
    void watch(ReaderStyle s,Runnable changed){
        observed=s;refresh=changed;observedTheme=s==null?null:resolved(s);
        boolean listen=s!=null&&!"off".equals(s.auto);
        if(listen&&!registered){
            IntentFilter filter=new IntentFilter(Intent.ACTION_TIME_TICK);
            filter.addAction(Intent.ACTION_TIME_CHANGED);filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
            filter.addAction(Intent.ACTION_CONFIGURATION_CHANGED);
            if(android.os.Build.VERSION.SDK_INT>=33)host.registerReceiver(clock,filter,Context.RECEIVER_NOT_EXPORTED);
            else host.registerReceiver(clock,filter);
            registered=true;
        }else if(!listen&&registered){host.unregisterReceiver(clock);registered=false;}
    }
    void trim(){cached=null;cachedKey="";}
    void close(){
        closed=true;watch(null,null);pending=null;notifyPicker=null;
        io.shutdownNow();requests.clear();cached=null;
    }
    private static boolean validKey(String key){return key!=null&&key.matches("[0-9a-f]{64}");}
    void apply(View view,ReaderStyle s){
        String id=resolved(s);int color=palette(s,id)[0];
        String key="custom".equals(id)?s.background:"";
        if(!validKey(key)){
            requests.remove(view);view.setBackgroundColor(color);return;
        }
        int opacity=255-Math.round(2.55f*s.overlay);
        String token=key+"/"+color+"/"+opacity;
        requests.put(view,token);
        if(key.equals(cachedKey)&&cached!=null){paint(view,cached,color,opacity);return;}
        view.setBackgroundColor(color);
        if(closed||!decoding.add(key))return;
        io.execute(()->{
            Bitmap image=null;
            try{image=decode(Files.readAllBytes(new File(folder,key).toPath()));}
            catch(Exception|OutOfMemoryError ignored){}
            Bitmap result=image;
            host.runOnUiThread(()->{
                decoding.remove(key);
                if(closed||result==null)return;
                cached=result;cachedKey=key;
                for(Map.Entry<View,String> item:requests.entrySet()){
                    View v=item.getKey();String[] parts=item.getValue().split("/");
                    if(v!=null&&key.equals(parts[0]))paint(v,result,Integer.parseInt(parts[1]),Integer.parseInt(parts[2]));
                }
            });
        });
    }
    private void paint(View view,Bitmap image,int color,int opacity){
        BitmapDrawable photo=new BitmapDrawable(host.getResources(),image);
        photo.setAlpha(opacity);photo.setFilterBitmap(true);
        view.setBackground(new LayerDrawable(new Drawable[]{new ColorDrawable(color),photo}){
            @Override public int getMinimumWidth(){return 0;}
            @Override public int getMinimumHeight(){return 0;}
            @Override protected void onBoundsChange(Rect bounds){
                super.onBoundsChange(bounds);
                float ratio=Math.max((float)bounds.width()/image.getWidth(),(float)bounds.height()/image.getHeight());
                int w=Math.round(ratio*image.getWidth()),h=Math.round(ratio*image.getHeight());
                int x=bounds.centerX()-w/2,y=bounds.centerY()-h/2;
                photo.setBounds(x,y,x+w,y+h);
            }
        });
    }
    private static byte[] read(InputStream stream,int cap)throws IOException{
        if(stream==null)throw new IOException("文件无法读取");
        try(InputStream in=stream;ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192];
            for(int n;(n=in.read(buf))!=-1;){
                if(n>cap-out.size())throw new IOException("文件过大");
                out.write(buf,0,n);
            }
            return out.toByteArray();
        }
    }
    static Bitmap decode(byte[] data)throws IOException{
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(data,0,data.length,o);
        if(o.outWidth<1||o.outHeight<1||o.outWidth>16384||o.outHeight>16384)
            throw new IOException("图片损坏或尺寸过大");
        o.inJustDecodeBounds=false;o.inSampleSize=1;
        while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>2048||
                (long)o.outWidth*o.outHeight/o.inSampleSize/o.inSampleSize>2500000)o.inSampleSize*=2;
        Bitmap result=BitmapFactory.decodeByteArray(data,0,data.length,o);
        if(result==null)throw new IOException("无法解码图片");
        return result;
    }
    private String store(byte[] bytes)throws Exception{
        Bitmap image=decode(bytes);
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        try{
            if(!image.compress(Bitmap.CompressFormat.JPEG,88,buffer)||buffer.size()>IMAGE_LIMIT)
                throw new IOException("请选择较小的背景图");
        }finally{image.recycle();}
        byte[] normalized=buffer.toByteArray();
        StringBuilder key=new StringBuilder();
        for(byte b:MessageDigest.getInstance("SHA-256").digest(normalized))key.append(String.format(Locale.ROOT,"%02x",b&255));
        folder.mkdirs();
        File target=new File(folder,key.toString());
        if(!target.isFile()){
            long total=normalized.length;
            File[] existing=folder.listFiles();
            if(existing!=null)for(File f:existing)total+=f.length();
            if(total>96L*1024*1024||folder.getUsableSpace()<normalized.length+16L*1024*1024)
                throw new IOException("背景图存储空间不足");
            File tmp=File.createTempFile("bg-",".tmp",folder);
            try{
                Files.write(tmp.toPath(),normalized);
                if(!tmp.renameTo(target))throw new IOException("背景图片保存失败");
            }finally{tmp.delete();}
        }
        return key.toString();
    }
    private static String hex(int value){return String.format(Locale.ROOT,"#%06X",value&0xffffff);}
    static JSONObject encode(ReaderStyle s)throws JSONException{
        int[] c=palette(s,s.theme);
        JSONObject o=new JSONObject().put("format","qidu-theme").put("version",1).put("overlay",s.overlay);
        for(int i=0;i<FIELDS.length;i++)o.put(FIELDS[i],hex(c[i]));
        return o;
    }
    static ReaderStyle parse(JSONObject o)throws Exception{
        if(!"qidu-theme".equals(o.optString("format"))||o.optInt("version")!=1)throw new IOException("不支持的主题格式");
        int[] c=new int[5];
        for(int i=0;i<c.length;i++){
            String v=o.getString(FIELDS[i]);
            if(!v.matches("#[0-9a-fA-F]{6}"))throw new IOException("颜色格式无效");
            c[i]=Color.parseColor(v);
        }
        ReaderStyle s=new ReaderStyle();
        s.theme="custom";s.paper=c[0];s.ink=c[1];s.title=c[2];s.selection=c[3];s.highlight=c[4];
        s.overlay=o.getInt("overlay");
        if(s.overlay<0||s.overlay>100||s.paper==s.ink||s.paper==s.title||s.highlight==s.selection)
            throw new IOException("遮罩或颜色对比无效");
        return s;
    }
    private static void copyColors(ReaderStyle target,ReaderStyle source){
        target.theme="custom";target.auto="off";
        target.paper=source.paper;target.ink=source.ink;target.title=source.title;
        target.selection=source.selection;target.highlight=source.highlight;
        target.overlay=source.overlay;target.background=source.background;
    }
    void pick(int code,ReaderStyle s,Runnable changed){
        pending=s;notifyPicker=changed;
        Intent intent=new Intent(code==EXPORT?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType(code==PHOTO?"image/*":code==IMPORT?"*/*":"application/json");
        if(code==EXPORT)intent.putExtra(Intent.EXTRA_TITLE,"QiduTheme.json");
        try{host.startActivityForResult(intent,code);}
        catch(ActivityNotFoundException e){host.toast("请启用系统文件选择器");pending=null;notifyPicker=null;}
    }
    void result(int request,int code,Intent data){
        if(request<PHOTO||request>EXPORT||pending==null)return;
        ReaderStyle s=pending;Runnable changed=notifyPicker;pending=null;notifyPicker=null;
        if(code!=Activity.RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        if(!"content".equals(uri.getScheme())){host.toast("请选择系统文档");return;}
        ReaderStyle snapshot=s.copy();
        io.execute(()->{
            try{
                ContentResolver files=host.getContentResolver();
                if(request==EXPORT){
                    JSONObject theme=encode(snapshot);
                    if("custom".equals(snapshot.theme)&&validKey(snapshot.background))
                        theme.put("image",Base64.getEncoder().encodeToString(Files.readAllBytes(new File(folder,snapshot.background).toPath())));
                    try(OutputStream stream=files.openOutputStream(uri,"wt")){
                        if(stream==null)throw new IOException("导出失败");
                        stream.write(theme.toString().getBytes(StandardCharsets.UTF_8));
                    }
                    host.runOnUiThread(()->{if(!closed)host.toast("主题已导出");});
                    return;
                }
                ReaderStyle next;
                if(request==PHOTO){
                    next=parse(encode(snapshot));next.background=store(read(files.openInputStream(uri),12*1024*1024));
                }else{
                    JSONObject theme=new JSONObject(new String(read(files.openInputStream(uri),3*1024*1024),StandardCharsets.UTF_8));
                    next=parse(theme);
                    if(theme.has("image"))next.background=store(Base64.getDecoder().decode(theme.getString("image")));
                }
                host.runOnUiThread(()->{if(!closed){copyColors(s,next);changed.run();}});
            }catch(Exception|OutOfMemoryError|StackOverflowError e){
                host.runOnUiThread(()->{if(!closed)host.toast(request==EXPORT?"导出失败，请检查可用空间和文件权限":"导入失败，请检查格式、图片大小或颜色对比");});
            }
        });
    }
    private TextView button(String label,Runnable action){
        TextView view=host.action(label,action);
        view.setPadding(host.dp(3),0,host.dp(3),0);view.setTextSize(14);
        return view;
    }
    void controls(LinearLayout container,ReaderStyle s,Runnable changed){
        LinearLayout body=host.box(false);
        container.addView(body);
        fill(body,s,changed,host.accent,host.night?0xfff1f5f6:0xff202c2b);
    }
    private void fill(LinearLayout body,ReaderStyle s,Runnable changed,int accent,int ink){
        body.removeAllViews();
        Runnable redraw=()->{changed.run();if(body.getParent()!=null)fill(body,s,changed,accent,ink);};
        for(int r=0;r<2;r++){
            LinearLayout row=host.box(true);body.addView(row);
            for(int j=r*4;j<r*4+4;j++){
                int index=j;
                String id=IDS[j];
                int[] c=palette(s,id);
                TextView chip=button(LABELS[index],()->{s.theme=id;s.auto="off";redraw.run();});
                chip.setSelected(id.equals(s.theme));
                chip.setTextColor(c[1]);
                GradientDrawable bg=new GradientDrawable();
                bg.setCornerRadius(host.dp(10));bg.setColor(c[0]);
                bg.setStroke(host.dp(chip.isSelected()?2:1),chip.isSelected()?c[1]:0x33666666);
                chip.setBackground(bg);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
                lp.setMargins(host.dp(2),host.dp(3),host.dp(2),host.dp(3));
                row.addView(chip,lp);
            }
        }
        String mode="system".equals(s.auto)?"跟随系统":"time".equals(s.auto)?
            String.format(Locale.ROOT,"%02d:00 日间 · %02d:00 夜间",s.dayHour,s.nightHour):"关闭";
        TextView auto=button("自动日夜 · "+mode,()->automatic(s,redraw));auto.setTextColor(accent);body.addView(auto);
        LinearLayout actions=host.box(true);body.addView(actions);
        host.weight(actions,button("自定义颜色",()->editor(s,redraw)));
        host.weight(actions,button("选择背景图",()->pick(PHOTO,s,redraw)));
        if("custom".equals(s.theme)&&validKey(s.background)){
            LinearLayout row=host.box(true);body.addView(row);
            TextView caption=host.label("遮罩 "+s.overlay+"%",13,ink);row.addView(caption,host.dp(80),-2);
            SeekBar slider=new SeekBar(host);slider.setMax(100);slider.setProgress(s.overlay);
            slider.setContentDescription("背景图片遮罩");
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                public void onStartTrackingTouch(SeekBar bar){}
                public void onStopTrackingTouch(SeekBar bar){}
                public void onProgressChanged(SeekBar bar,int value,boolean user){
                    s.overlay=value;caption.setText("遮罩 "+value+"%");changed.run();
                }
            });
            row.addView(slider,new LinearLayout.LayoutParams(0,host.dp(48),1));
            TextView remove=button("移除背景",()->{s.background="";redraw.run();});
            remove.setTextColor(accent);row.addView(remove);
        }
        LinearLayout files=host.box(true);body.addView(files);
        host.weight(files,button("保存主题",()->save(s)));
        host.weight(files,button("我的主题",()->list(s,redraw)));
        LinearLayout share=host.box(true);body.addView(share);
        host.weight(share,button("导入主题",()->pick(IMPORT,s,redraw)));
        host.weight(share,button("导出主题",()->pick(EXPORT,s,redraw)));
        if("custom".equals(s.theme)&&validKey(s.background))
            body.addView(host.label("导出主题时会包含所选背景图。",12,ink));
        for(LinearLayout row:new LinearLayout[]{actions,files,share})
            for(int i=0;i<row.getChildCount();i++)((TextView)row.getChildAt(i)).setTextColor(accent);
    }
    private void automatic(ReaderStyle s,Runnable changed){
        new AlertDialog.Builder(host).setTitle("自动日夜切换")
            .setItems(new String[]{"关闭","跟随系统","按时间切换"},(d,i)->{
                if(i<2){s.auto=i==0?"off":"system";changed.run();return;}
                LinearLayout row=host.box(true);
                NumberPicker day=new NumberPicker(host),night=new NumberPicker(host);
                for(NumberPicker picker:new NumberPicker[]{day,night}){
                    picker.setMinValue(0);picker.setMaxValue(23);
                    boolean morning=picker==day;picker.setValue(morning?s.dayHour:s.nightHour);
                    picker.setFormatter(hour->(morning?"日间 ":"夜间 ")+hour+":00");
                    picker.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                    host.weight(row,picker);
                }
                AlertDialog dialog=new AlertDialog.Builder(host).setTitle("日间与夜间开始时间")
                    .setView(row).setNegativeButton("取消",null).setPositiveButton("应用",null).show();
                dialog.getButton(-1).setOnClickListener(v->{
                    if(day.getValue()==night.getValue()){host.toast("两个时间不能相同");return;}
                    s.auto="time";s.dayHour=day.getValue();s.nightHour=night.getValue();
                    dialog.dismiss();changed.run();
                });
            }).show();
    }
    private LinearLayout form(){
        LinearLayout form=host.box(false);form.setPadding(host.dp(18),host.dp(4),host.dp(18),host.dp(4));
        return form;
    }
    private void editor(ReaderStyle s,Runnable changed){
        LinearLayout form=form();
        int[] c=palette(s,s.theme);
        LinearLayout preview=host.box(false);
        preview.setPadding(host.dp(12),host.dp(5),host.dp(12),host.dp(5));
        TextView heading=host.label("第一章  山间来信",16,c[2]);
        TextView body=host.label("风穿过松林，山下亮起第一盏灯。",14,c[1]);
        TextView selection=host.label("已选中的文字",14,c[3]);
        preview.addView(heading);preview.addView(body);preview.addView(selection,-2,-2);form.addView(preview);
        Runnable repaint=()->{
            host.round(preview,c[0],10);heading.setTextColor(c[2]);body.setTextColor(c[1]);
            selection.setTextColor(c[3]);selection.setBackgroundColor(c[4]);
        };
        repaint.run();
        String[] names={"背景","正文","标题","选中文字","高亮背景"};
        EditText[] fields=new EditText[5];
        for(int i=0;i<5;i++){
            LinearLayout row=host.box(true);form.addView(row);
            row.addView(host.label(names[i],14,0xff263633),host.dp(74),-2);
            EditText field=fields[i]=new EditText(host);
            field.setText(hex(c[i]));field.setSingleLine();field.setSelectAllOnFocus(true);
            field.setContentDescription(names[i]+"颜色");field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7)});
            host.weight(row,field);
            final int channel=i;
            TextView sample=host.label("",12,Color.BLACK);row.addView(sample,host.dp(28),host.dp(28));
            host.round(sample,c[i],6);
            field.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence t,int start,int count,int after){}
                public void onTextChanged(CharSequence t,int start,int before,int count){}
                public void afterTextChanged(android.text.Editable t){
                    if(t.toString().matches("#[0-9a-fA-F]{6}")){
                        c[channel]=Color.parseColor(t.toString());host.round(sample,c[channel],6);
                        repaint.run();
                    }
                }
            });
        }
        ScrollView scroll=new ScrollGrip.Pane(host);scroll.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(host).setTitle("自定义颜色 · #RRGGBB").setView(scroll)
            .setPositiveButton("应用",null).setNegativeButton("取消",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            try{
                JSONObject o=encode(s);
                for(int i=0;i<5;i++)o.put(FIELDS[i],fields[i].getText().toString().trim());
                ReaderStyle next=parse(o);if("custom".equals(s.theme))next.background=s.background;
                copyColors(s,next);dialog.dismiss();changed.run();
            }catch(Exception e){host.toast("请输入 #RRGGBB，文字与背景不能同色");}
        });
    }
    private void save(ReaderStyle s){
        LinearLayout form=form();EditText name=new EditText(host);form.addView(name);
        name.setSingleLine();name.setHint("主题名称");name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(28)});
        AlertDialog dialog=new AlertDialog.Builder(host).setTitle("保存主题").setView(form)
            .setNegativeButton("取消",null).setPositiveButton("保存",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            String key=name.getText().toString().trim();
            if(key.isEmpty()){name.setError("请输入主题名称");return;}
            if(saved.contains(key)){name.setError("名称已使用，请换一个名称");return;}
            saved.edit().putString(key,s.encode()).apply();dialog.dismiss();host.toast("主题已保存");
        });
    }
    private void list(ReaderStyle s,Runnable changed){
        String[] names=saved.getAll().keySet().toArray(new String[0]);Arrays.sort(names);
        if(names.length==0){host.toast("还没有保存的主题");return;}
        new AlertDialog.Builder(host).setTitle("我的主题").setItems(names,(d,i)->{
            String key=names[i];
            new AlertDialog.Builder(host).setTitle(key).setPositiveButton("使用",(dlg,index)->{
                ReaderStyle chosen=ReaderStyle.decode(saved.getString(key,null));
                copyColors(s,chosen);s.theme=chosen.theme;s.auto=chosen.auto;
                s.dayHour=chosen.dayHour;s.nightHour=chosen.nightHour;changed.run();
            }).setNeutralButton("删除",(dlg,index)->new AlertDialog.Builder(host).setTitle("删除主题「"+key+"」？")
                .setPositiveButton("删除",(prompt,j)->saved.edit().remove(key).apply()).setNegativeButton("取消",null).show())
                .setNegativeButton("取消",null).show();
        }).show();
    }
}
