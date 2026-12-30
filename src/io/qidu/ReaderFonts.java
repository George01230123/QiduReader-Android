// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.app.*;
import android.content.*;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** The reader stores only stable font IDs. SAF grants are needed only while copying. */
final class ReaderFonts {
    static final int PICK=83;
    static final long MAX_BYTES=48L*1024*1024;
    private static final long MAX_TOTAL=256L*1024*1024;
    private static final String[] SYSTEM={"default","serif","sans","mono","zcool"};
    private static final Pattern IMPORTED=Pattern.compile("[a-f0-9]{64}");
    private final Main host;
    private final File dir;
    private final SharedPreferences registry;
    private final LruCache<String,Typeface> faces=new LruCache<>(8);
    private final Set<String> broken=new HashSet<>();
    private Consumer<String> pending;

    ReaderFonts(Main host){
        this.host=host;
        registry=host.getSharedPreferences("reader.fonts",Context.MODE_PRIVATE);
        dir=new File(host.getFilesDir(),"reader-fonts");
        Main.io.execute(this::purgeRemoved);
    }
    // A platform font engine may retain a mapped file while the old page is visible.
    // Remove its registry entry immediately and retry physical deletion at the next start.
    private synchronized void purgeRemoved(){
        for(String key:registry.getAll().keySet()){
            if(!key.startsWith("pendingDelete."))continue;
            String id=key.substring("pendingDelete.".length());
            if(!imported(id)||registry.contains("name."+id))continue;
            File target=new File(dir,id);
            if(!target.exists()||target.delete())registry.edit().remove(key).apply();
        }
    }
    private static boolean imported(String id){return id!=null&&IMPORTED.matcher(id).matches();}
    String name(String id){
        if(id==null)return "系统默认";
        switch(id){
            case "serif":return "系统衬线";
            case "sans":return "系统无衬线";
            case "mono":return "系统等宽";
            case "zcool":return "站酷小薇";
            default:return imported(id)?registry.getString("name."+id,"系统默认"): "系统默认";
        }
    }
    private synchronized Typeface load(String id){
        if(id==null||broken.contains(id))return null;
        if(imported(id)&&!registry.contains("name."+id))return null;
        Typeface cached=faces.get(id);
        if(cached!=null)return cached;
        Typeface base=null;
        try{
            switch(id){
                case "default":base=Typeface.DEFAULT;break;
                case "serif":base=Typeface.SERIF;break;
                case "sans":base=Typeface.SANS_SERIF;break;
                case "mono":base=Typeface.MONOSPACE;break;
                case "zcool":base=host.getResources().getFont(R.font.zcoolxiaowei);break;
                default:
                    if(!imported(id)||!registry.contains("name."+id))return null;
                    File file=new File(dir,id);
                    if(file.isFile()&&file.length()<=MAX_BYTES)base=new Typeface.Builder(file).build();
            }
        }catch(RuntimeException ignored){}
        if(base!=null)faces.put(id,base);else broken.add(id);
        return base;
    }
    synchronized Typeface face(String id,int weight){
        Typeface base=load(id);
        if(base==null)base=Typeface.DEFAULT;
        if(weight==400)return base;
        if(Build.VERSION.SDK_INT>=28)return Typeface.create(base,Math.max(100,Math.min(900,weight)),false);
        return Typeface.create(base,weight>=600?Typeface.BOLD:Typeface.NORMAL);
    }
    // Check SFNT bounds before handing untrusted data to the platform font parser.
    static void validate(File file)throws IOException{
        try(RandomAccessFile in=new RandomAccessFile(file,"r")){
            long bytes=in.length();
            if(bytes<12||bytes>MAX_BYTES)throw new IOException("字体文件大小异常");
            int header=in.readInt();
            boolean otf=header==0x4f54544f;
            if(!otf&&header!=0x00010000&&header!=0x74727565)throw new IOException("仅支持单个 TTF 或 OTF 字体");
            int count=in.readUnsignedShort();
            int start=12+count*16;
            if(count<6||count>512||start>bytes)throw new IOException("字体表目录不完整");
            Set<String> tags=new HashSet<>();
            long head=0;
            for(int i=0;i<count;i++){
                in.seek(12+i*16);
                byte[] raw=new byte[4];in.readFully(raw);
                String tag=new String(raw,StandardCharsets.US_ASCII);
                in.readInt();
                long offset=Integer.toUnsignedLong(in.readInt()),len=Integer.toUnsignedLong(in.readInt());
                if(!tags.add(tag)||offset<start||offset+len>bytes)throw new IOException("字体表损坏或被截断");
                if(tag.equals("head")&&len>=54)head=offset;
            }
            if(head==0||!tags.containsAll(Arrays.asList("cmap","name","hhea","hmtx","maxp"))||
                !(otf?(tags.contains("CFF ")||tags.contains("CFF2")):(tags.contains("glyf")&&tags.contains("loca"))))
                throw new IOException("字体缺少必要的字形或映射表");
            in.seek(head+12);
            if(in.readInt()!=0x5f0f3cf5)throw new IOException("字体头校验失败");
        }
    }
    String install(InputStream input,String label)throws Exception{
        if(input==null)throw new IOException("无法打开字体文件");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("无法创建字体目录");
        File tmp=File.createTempFile("font-",".part",dir);
        try{
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            long size=0;
            try(FileOutputStream out=new FileOutputStream(tmp)){
                byte[] buffer=new byte[32768];
                for(int n;(n=input.read(buffer))!=-1;){
                    size+=n;
                    if(size>MAX_BYTES)throw new IOException("单个字体最多 48 MiB");
                    if(dir.getUsableSpace()<16L*1024*1024+n)throw new IOException("剩余空间不足");
                    out.write(buffer,0,n);digest.update(buffer,0,n);
                }
                out.getFD().sync();
            }
            validate(tmp);
            StringBuilder code=new StringBuilder();
            for(byte b:digest.digest())code.append(String.format(Locale.ROOT,"%02x",b&255));
            String id=code.toString();
            String name=label.replaceAll("[\\p{Cc}\\p{Cf}]","").replaceFirst("(?i)\\.(ttf|otf)$","").trim();
            if(name.isEmpty())name="导入字体 "+id.substring(0,6);
            if(name.length()>64)name=name.substring(0,64);
            synchronized(this){
                File dest=new File(dir,id);
                long total=size;
                File[] files=dir.listFiles();
                if(files!=null)for(File f:files)if(imported(f.getName())&&!f.equals(dest))total+=f.length();
                if(total>MAX_TOTAL)throw new IOException("已达 256 MiB 字体空间上限，请删除不使用的字体");
                // Identical bytes use the same private file and the same style reference.
                boolean existing=dest.isFile()&&dest.length()==size&&(registry.contains("name."+id)||registry.contains("pendingDelete."+id));
                if(!existing&&!tmp.renameTo(dest))throw new IOException("字体保存失败");
                Typeface base;
                try{
                    base=new Typeface.Builder(dest).build();
                    if(base==null)throw new IOException("系统无法加载此字体");
                }catch(IOException|RuntimeException error){
                    if(!existing)dest.delete();
                    throw error;
                }
                registry.edit().remove("pendingDelete."+id).putString("name."+id,name).apply();
                broken.remove(id);faces.put(id,base);
            }
            return id;
        }finally{tmp.delete();}
    }
    synchronized boolean remove(String id){
        if(!imported(id)||!registry.contains("name."+id))return false;
        File target=new File(dir,id);
        faces.remove(id);broken.remove(id);
        SharedPreferences.Editor editor=registry.edit().remove("name."+id).remove("star."+id);
        if(target.exists()&&!target.delete())editor.putBoolean("pendingDelete."+id,true);
        editor.apply();
        return true;
    }
    void result(int request,int code,Intent data){
        if(request!=PICK)return;
        Consumer<String> choose=pending;pending=null;
        if(code!=Activity.RESULT_OK||data==null)return;
        Uri uri=data.getData();
        if(uri==null||!"content".equals(uri.getScheme())){host.toast("请选择系统文档中的字体");return;}
        host.toast("正在检查字体…");
        Main.io.execute(()->{
            try(InputStream stream=host.getContentResolver().openInputStream(uri)){
                String id=install(stream,host.display(uri));
                host.runOnUiThread(()->{
                    if(host.isDestroyed()||host.isFinishing())return;
                    if(choose!=null)choose.accept(id);
                    host.toast("已导入 "+name(id));
                });
            }catch(Exception error){
                String message=error instanceof IOException&&error.getMessage()!=null&&!error.getMessage().contains("/")?
                    error.getMessage():"字体损坏、不可读或系统不支持";
                host.runOnUiThread(()->{if(!host.isDestroyed())host.toast(message);});
            }
        });
    }
    private void pick(Consumer<String> choose){
        Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try{pending=choose;host.startActivityForResult(pick,PICK);}
        catch(ActivityNotFoundException e){pending=null;host.toast("未找到系统文件选择器");}
    }
    private boolean favorite(String id){return registry.getBoolean("star."+id,false);}
    private void license(){
        try(InputStream in=host.getResources().openRawResource(R.raw.zcoolxiaowei_license);
            Scanner reader=new Scanner(in,"UTF-8").useDelimiter("\\A")){
            new AlertDialog.Builder(host).setTitle("站酷小薇 · SIL OFL 1.1")
                .setMessage(reader.next()).setPositiveButton("关闭",null).show();
        }catch(Exception e){host.toast("无法读取许可文本");}
    }
    void show(String selected,Consumer<String> choose){
        Dialog dialog=new Dialog(host);
        dialog.setOwnerActivity(host);
        // The font picker sits above the settings sheet and must close with that sheet.
        if(host.panel!=null&&host.panel.getWindow()!=null){
            View anchor=host.panel.getWindow().getDecorView();
            View.OnAttachStateChangeListener listener=new View.OnAttachStateChangeListener(){
                public void onViewAttachedToWindow(View v){}
                public void onViewDetachedFromWindow(View v){dialog.dismiss();}
            };
            anchor.addOnAttachStateChangeListener(listener);
            dialog.setOnDismissListener(d->anchor.removeOnAttachStateChangeListener(listener));
        }
        LinearLayout body=host.box(false),bar=host.box(true);
        body.setBackgroundColor(host.paper);
        body.setPadding(host.dp(14),host.dp(6),host.dp(14),host.dp(10));
        host.weight(bar,host.label("字体管理",18,host.ink));
        bar.addView(host.action("导入",()->{dialog.dismiss();pick(choose);}));
        bar.addView(host.action("关闭",dialog::dismiss));body.addView(bar);
        body.addView(host.label("TTF / OTF · 单个最多 48 MiB · 收藏置顶",12,host.muted));
        List<String> ids=new ArrayList<>(Arrays.asList(SYSTEM));
        for(String key:registry.getAll().keySet())if(key.startsWith("name.")&&imported(key.substring(5)))ids.add(key.substring(5));
        ids.sort(Comparator.comparing(id->!favorite(id)));
        ListView list=new ScrollGrip.Rows(host);
        list.setAdapter(new BaseAdapter(){
            public int getCount(){return ids.size();}
            public String getItem(int i){return ids.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View recycled,ViewGroup parent){
                String id=getItem(i);
                LinearLayout row=host.box(true),sample=host.box(false);
                TextView title=host.label((id.equals(selected)?"✓  ":"")+name(id),14,id.equals(selected)?host.accent:host.ink);
                title.setMaxLines(2);
                TextView preview=host.label("山间有风，书中有远方。 Aa",17,host.ink);
                preview.setMaxLines(2);
                sample.addView(title);sample.addView(preview);host.weight(row,sample);
                sample.setOnClickListener(v->{
                    if(load(id)==null){host.toast("字体不可用，已回退系统默认");choose.accept("default");}
                    else choose.accept(id);
                    dialog.dismiss();
                });
                // Previews are built only for visible rows. Do not retain views in the cache.
                Typeface ready=faces.get(id);
                if(ready!=null)preview.setTypeface(ready);
                else if(imported(id)){
                    preview.setText("加载预览…");
                    Main.io.execute(()->{
                        Typeface loaded=load(id);
                        host.runOnUiThread(()->{
                            if(!dialog.isShowing()||host.isDestroyed())return;
                            preview.setTypeface(loaded);
                            preview.setText(loaded==null?"字体无法加载":"山间有风，书中有远方。 Aa");
                        });
                    });
                }else preview.setTypeface(face(id,400));
                TextView star=host.action(favorite(id)?"★":"☆",()->{
                    registry.edit().putBoolean("star."+id,!favorite(id)).apply();
                    ids.sort(Comparator.comparing(key->!favorite(key)));notifyDataSetChanged();
                });
                star.setContentDescription((favorite(id)?"取消收藏":"收藏")+name(id));row.addView(star);
                if(imported(id))row.addView(host.action("删除",()->new AlertDialog.Builder(host)
                    .setTitle("删除字体？").setMessage(name(id)+"\n引用此字体的方案将使用系统默认字体。")
                    .setNegativeButton("取消",null).setPositiveButton("删除",(d,w)->{
                        if(!remove(id)){host.toast("无法删除字体");return;}
                        ids.remove(id);notifyDataSetChanged();
                        if(id.equals(selected)){choose.accept("default");dialog.dismiss();}
                    }).show()));
                return row;
            }
        });
        body.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        body.addView(host.action("站酷小薇 · 字体许可",this::license));
        dialog.setContentView(body);dialog.show();
        Window w=dialog.getWindow();
        if(w!=null){w.setGravity(Gravity.BOTTOM);w.setLayout(-1,Math.round(host.getWindow().getDecorView().getHeight()*.82f));}
    }
}
