// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;
import android.app.*;
import android.os.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import android.text.*;
import android.text.style.*;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.database.Cursor;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.security.*;
import java.util.concurrent.*;

public class Main extends Activity {
 SharedPreferences prefs;
 File root;
 Book book;
 String id;
 int paper,ink,accent,muted,card,size,margin,spacing;
 boolean night,white,locked,busy;
 int offset,back=-1;
 volatile int epoch;
 boolean moving,footnote,anchored;
 int anchorTop,anchorIndex;
 void goBack(){int dest=back;back=-1;footnote=false;closePanel();if(dest>=0)render(dest);}

 ListView list;
 LinearLayout page;
 Dialog panel;
 GestureDetector taps;
 long last;
 static final ExecutorService io=Executors.newSingleThreadExecutor();
 int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 int color(String c){return Color.parseColor(c);}
 void theme(){
  night=prefs.getBoolean("night",false);white=prefs.getBoolean("white",false);
  size=prefs.getInt("size",19);margin=prefs.getInt("margin",18);spacing=prefs.getInt("line",165);
  paper=color(night?"#1C2122":white?"#FFFFFF":"#F7F3E9");
  ink=color(night?"#D6D7CD":"#282F2B");accent=color(night?"#9CD6BC":"#225F50");
  muted=color(night?"#A7ADA9":"#646D65");card=color(night?"#2A3132":white?"#EEF4F1":"#EEE9DC");
  getWindow().setStatusBarColor(paper);getWindow().setNavigationBarColor(paper);
  getWindow().getDecorView().setSystemUiVisibility(night?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
 }
 LinearLayout box(boolean row){
  LinearLayout l=new LinearLayout(this);l.setOrientation(row?0:1);l.setGravity(Gravity.CENTER_VERTICAL);return l;
 }
 TextView label(String s,int sp,int c){
  TextView v=new TextView(this);v.setText(s);v.setTextSize(sp);v.setTextColor(c);v.setGravity(Gravity.CENTER_VERTICAL);v.setPadding(0,dp(5),0,dp(5));return v;
 }
 void round(View v,int c,int r){GradientDrawable g=new GradientDrawable();g.setColor(c);g.setCornerRadius(dp(r));v.setBackground(g);}
 TextView action(String s,Runnable fn){
  TextView v=label(s,16,accent);v.setGravity(17);v.setMinHeight(dp(48));v.setPadding(dp(12),0,dp(12),0);v.setOnClickListener(x->fn.run());return v;
 }
 void weight(LinearLayout l,View v){l.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
 void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
 void screen(){
  theme();page=box(false);page.setBackgroundColor(paper);
  page.setOnApplyWindowInsetsListener((v,in)->{
   if(Build.VERSION.SDK_INT>=35)v.setPadding(in.getSystemWindowInsetLeft(),in.getSystemWindowInsetTop(),in.getSystemWindowInsetRight(),in.getSystemWindowInsetBottom());return in;
  });
  setContentView(page);
 }
 boolean firstDisplay=true;
 public void onCreate(Bundle state){
  super.onCreate(state);prefs=getSharedPreferences("reader",0);root=new File(getFilesDir(),"books");root.mkdirs();
  io.execute(()->{File[] fs=root.listFiles();if(fs!=null)for(File f:fs)if(f.getName().startsWith("tmp"))remove(f);});
  shelf();
 }
 void remove(File dir){File[] files=dir.listFiles();if(files!=null)for(File f:files)f.delete();dir.delete();}
 void shelf(){
  save();epoch++;if(book!=null)book.close();book=null;marks=null;pendingBookmark=null;chapterLabel=percentLabel=null;taps=null;list=null;id=null;back=-1;footnote=false;locked=false;busy=false;
  prefs.edit().remove("active").commit();screen();
  LinearLayout body=box(false);body.setPadding(dp(22),dp(24),dp(22),dp(20));
  File[] fs=root.listFiles(f->f.getName().length()==64&&new File(f,"index").exists());
  if(fs==null||fs.length==0){
   FrameLayout home=new FrameLayout(this);page.addView(home,new LinearLayout.LayoutParams(-1,0,1));ScrollView empty=new ScrollView(this);empty.setFillViewport(true);home.addView(empty,-1,-1);empty.addView(body);body.setGravity(17);
   ImageView icon=new ImageView(this);icon.setImageDrawable(getApplicationInfo().loadIcon(getPackageManager()));body.addView(icon,dp(78),dp(78));
   TextView logo=label("栖读",32,accent);logo.setTypeface(Typeface.SERIF,1);logo.setGravity(Gravity.CENTER);body.addView(logo);
   TextView subtitle=label("把喜欢的书，留在手边",15,muted);subtitle.setGravity(Gravity.CENTER);body.addView(subtitle);
   TextView start=action("＋  导入 TXT / EPUB",this::pick);round(start,accent,26);start.setTextColor(paper);
   LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(238),dp(54));lp.topMargin=dp(36);body.addView(start,lp);
   TextView tip=label("会保存一份本地副本，卸载前请保留原书",12,muted);tip.setGravity(17);body.addView(tip);extras(body);homeSettingsButton();return;
  }
  Arrays.sort(fs,(a,b)->Long.compare(prefs.getLong(b.getName()+"time",0),prefs.getLong(a.getName()+"time",0)));
  FrameLayout home=new FrameLayout(this);page.addView(home,new LinearLayout.LayoutParams(-1,0,1));ScrollView scroll=new ScrollView(this);home.addView(scroll,-1,-1);body.setPadding(dp(22),dp(24),dp(22),dp(20));scroll.addView(body);
  LinearLayout header=box(true);body.addView(header);TextView logo=label("栖读",30,accent);logo.setTypeface(Typeface.SERIF,1);weight(header,logo);header.addView(action("＋ 导入",this::pick));
  extras(body);
  for(int i=0;i<fs.length;i++){
   File f=fs[i];String k=f.getName(),name=prefs.getString(k+"name","未命名");
   if(i<2)body.addView(label(i==0?"\n继续阅读":"\n最近阅读",14,muted));
   LinearLayout item=box(false);item.setPadding(dp(16),dp(14),dp(16),dp(14));
   if(i==0)round(item,night?color("#304C44"):color("#20594D"),18);
   TextView title=label(name.replaceFirst("(?i)\\.(txt|epub)$",""),i==0?23:18,i==0?Color.WHITE:ink);title.setMaxLines(2);item.addView(title);
   String progress=prefs.getString(k+"desc",prefs.getString(k+"format","")+"   ·   未读");
   item.addView(label(progress,14,i==0?color("#D1E8DB"):muted));
   item.setOnClickListener(v->open(k));
   item.setOnLongClickListener(v->{new AlertDialog.Builder(this).setTitle("移出《"+name+"》？").setMessage("会删除应用内副本和阅读进度，原文件不受影响。").setNegativeButton("取消",null).setPositiveButton("移出",(d,w)->{
    remove(f);SharedPreferences.Editor ed=prefs.edit();for(String key:prefs.getAll().keySet())if(key.startsWith(k))ed.remove(key);ed.commit();shelf();
   }).show();return true;});body.addView(item,-1,-2);
  }
  homeSettingsButton();
 }
 static final String RELEASES="https://github.com/George01230123/QiduReader-Android/releases/";
 static final String FULL_APK=RELEASES+"download/v0.4.0-preview08/QiduReader-Full-0.4.0-preview08.apk";
 String edition(){return "Lite · 离线版";}
 void sourceCenter(){
  try{
   startActivity(new Intent().setClassName("io.qidu.full","io.qidu.FullMain")
       .putExtra("showSources",true));
   return;
  }catch(ActivityNotFoundException|SecurityException unavailable){}
  new AlertDialog.Builder(this).setTitle("书源需要 Full 版")
   .setMessage("当前是 Lite 离线版。安装「栖读 Full」后，在首页点书源即可导入 JSON 或试读示例。两个版本可以并存，书架和进度独立，无需卸载 Lite。")
   .setNegativeButton("关闭",null).setNeutralButton("版本说明",(d,i)->openReleasePage(RELEASES+"latest")).setPositiveButton("下载 Full",(d,i)->openReleasePage(FULL_APK)).show();
 }
 void homeSettingsButton(){
  LinearLayout dock=box(true);dock.setPadding(dp(16),dp(6),dp(16),dp(10));
  TextView name=label(edition(),13,muted);
  weight(dock,name);
  TextView sources=action("书源",this::sourceCenter);round(sources,accent,22);sources.setTextColor(paper);
  dock.addView(sources,dp(84),dp(48));dock.addView(action("⚙ 设置",this::homeSettings));
  page.addView(dock,-1,-2);
 }
 void homeSettings(){
  LinearLayout l=box(false);l.setPadding(dp(18),dp(10),dp(18),dp(12));
  LinearLayout head=box(true);weight(head,label("设置",20,ink));head.addView(action("关闭",this::closePanel));l.addView(head);
  l.addView(label(edition()+"  "+BuildConfig.VERSION_NAME,14,accent));
  l.addView(label("阅读方式",16,ink));
  modeChoices(l);
  updateSettings(l);
  ScrollView wrap=new ScrollView(this);wrap.addView(l);showSheet(wrap,-2);
 }
 void updateSettings(LinearLayout panel){
  panel.addView(label("应用更新",16,ink));panel.addView(label("Lite 仅供离线阅读。想导入书源，请安装 Full，两个版本的书架独立。",13,muted));
  panel.addView(action("下载 Full 书源版",()->openReleasePage(FULL_APK)));
  panel.addView(action("在浏览器中检查新版",()->openReleasePage("https://github.com/George01230123/QiduReader-Android/releases/latest")));
 }
 void openReleasePage(String link){
  try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(link)));}catch(Exception e){toast("未找到可打开链接的应用");}
 }
 void extras(LinearLayout body){}
 void pick(){
  Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
  startActivityForResult(i,7);
 }
 String display(Uri uri){
  try(Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
   if(c!=null&&c.moveToFirst()&&c.getString(0)!=null)return c.getString(0);
  }catch(Exception ignored){}return "未命名";
 }
 void waiting(String msg){busy=true;screen();page.setGravity(17);page.addView(new ProgressBar(this));page.addView(label(msg,16,accent));}
 String ingest(Uri uri,int[] count)throws Exception{
  String name=display(uri);Book.checkName(name);File tmp=new File(root,"tmp"+UUID.randomUUID());if(!tmp.mkdir())throw new IOException("无法创建副本");
  try{
   MessageDigest md=MessageDigest.getInstance("SHA-256");
   try(InputStream in=getContentResolver().openInputStream(uri);FileOutputStream out=new FileOutputStream(new File(tmp,"raw"))){
    long bytes=0;byte[] a=new byte[65536];for(int n;(n=in.read(a))>0;){bytes+=n;if(bytes>256L*1024*1024)throw new IOException("文件超过 256 MiB");out.write(a,0,n);md.update(a,0,n);}
   }
   StringBuilder key=new StringBuilder();for(byte b:md.digest())key.append(String.format(Locale.US,"%02x",b&255));
   String k=key.toString(); File dest=new File(root,k);
   if(dest.exists()){count[1]++;return k;}
   Book b=Book.build(tmp,name,null);
   if(!tmp.renameTo(dest))throw new IOException("无法保存，请检查剩余空间");
   prefs.edit().putString(k+"name",name).putString(k+"format",b.encoding==null?"EPUB":"TXT").putLong(k+"time",System.currentTimeMillis()).commit();
   count[0]++;return k;
  }finally{remove(tmp);}
 }
 protected void onActivityResult(int req,int result,Intent data){
  super.onActivityResult(req,result,data);if(result!=RESULT_OK||data==null||req!=7)return;
  ArrayList<Uri> uris=new ArrayList<>();ClipData clip=data.getClipData();
  if(clip!=null)for(int i=0;i<clip.getItemCount();i++)uris.add(clip.getItemAt(i).getUri());else if(data.getData()!=null)uris.add(data.getData());
  waiting("正在导入并建立目录…");
  io.execute(()->{
   int[] count={0,0,0};String k=null;StringBuilder errors=new StringBuilder();
   for(Uri u:uris)try{k=ingest(u,count);}catch(Exception e){count[2]++;errors.append("\n").append(display(u)).append(" · ").append(error(e));}
   final String target=k;
   runOnUiThread(()->{if(isDestroyed())return;if(uris.size()==1&&target!=null){busy=false;open(target);}else{
    shelf();new AlertDialog.Builder(this).setTitle("导入结果").setMessage("新增 "+count[0]+" 本，重复 "+count[1]+" 本，失败 "+count[2]+" 本"+errors).setPositiveButton("知道了",null).show();
   }});
  });
 }
 String error(Exception e){
  if(e instanceof java.nio.charset.CharacterCodingException)return "文本编码无法识别";
  if(e instanceof ZipException||e instanceof org.xml.sax.SAXException)return "EPUB 损坏或排版不受支持";
  if(e instanceof IOException&&e.getMessage()!=null)return e.getMessage().contains("ENOSPC")?"存储空间不足":e.getMessage();
  return "无法读取，请检查文件";
 }
 Bookmarks marks;
 org.json.JSONObject pendingBookmark;
 String bookmarkGroup(){return id;}
 void jumpBookmark(org.json.JSONObject mark){
  if(!id.equals(mark.optString("id"))||book.find(mark.optInt("pos",-1))<0){toast("书签已失效");return;}
  back=current();footnote=false;pendingBookmark=mark;render(mark.optInt("pos"));
 }
 File bookDir(String k){return new File(root,k);}
 void open(String k){
  if(busy)return;waiting("正在打开…");prefs.edit().remove("active").commit();
  io.execute(()->{
   try{
    Book b=Book.open(bookDir(k));
    runOnUiThread(()->{
     if(isDestroyed()){b.close();return;}
     busy=false;book=b;id=k;offset=prefs.getInt(k+"pos",0);
     if(pendingBookmark!=null&&k.equals(pendingBookmark.optString("id")))offset=pendingBookmark.optInt("pos",offset);
     if(b.find(offset)<0){book.close();book=null;shelf();toast("位置无效，已保留原记录");return;}
     prefs.edit().putString("active",k).putLong(k+"time",System.currentTimeMillis()).commit();
     render(offset);
    });
   }catch(Exception e){runOnUiThread(()->{if(!isDestroyed()){shelf();toast(error(e));}});}
  });
 }
 TextView chapterLabel,percentLabel;
 String chapter(int row){
  int index=book.chapterIndex(row);
  return index<0?(book.encoding==null?"EPUB":"TXT"):book.toc.get(book.chapters[index]);
 }
 void jumpTo(int row){
  if(locked||row<0||row>=book.rows.size())return;
  footnote=false;back=offset;saveAt(back);closePanel();render(book.rows.get(row).start);
 }
 int current(){
  if(locked||list==null||list.getChildCount()==0)return offset;
  View v=list.getChildAt(0);int i=list.getFirstVisiblePosition();
  if(anchored&&anchorIndex==i&&anchorTop==v.getTop())return offset;
  if(i<0||i>=book.rows.size())return offset;
  Book.Row r=book.rows.get(i);
  if(v instanceof TextView){
   TextView t=(TextView)v;Layout l=t.getLayout();
   if(l!=null)return r.start+Math.min(r.len-1,l.getLineStart(l.getLineForVertical(Math.max(0,-t.getTop()+list.getPaddingTop()-t.getTotalPaddingTop()+t.getScrollY()))));
  }return r.start;
 }
 void save(){
  if(book==null||locked||panel!=null&&panel.isShowing())return;
  offset=current();saveAt(offset);
 }
 void saveAt(int position){
  if(book==null||id==null)return;int i=book.find(position);if(i<0)return;Book.Row row=book.rows.get(i);
  if(marks!=null)marks.refresh(position);
  String name=chapter(i),percent=(100L*position/book.length)+"%";
  if(chapterLabel!=null){
   if(book.chapterIndex(i)<0)name=prefs.getString(id+"name",name);
   if(!TextUtils.equals(chapterLabel.getText(),name))chapterLabel.setText(name);
   if(!TextUtils.equals(percentLabel.getText(),percent))percentLabel.setText(percent);
  }
  SharedPreferences.Editor e=prefs.edit().putInt(id+"pos",position).putString(id+"desc",chapter(i)+"   ·   "+percent).putString(id+"resource",row.source).putString(id+"encoding",book.encoding);
  try{String s=book.read(i);int a=Math.max(0,Math.min(s.length(),position-row.start));e.putString(id+"quote",s.substring(a,Math.min(s.length(),a+32)));}catch(Exception ignored){}
  e.apply();last=SystemClock.uptimeMillis();
 }
 protected void onPause(){save();super.onPause();}
 protected void onDestroy(){epoch++;if(panel!=null)panel.dismiss();if(book!=null)book.close();super.onDestroy();}
 public void onBackPressed(){if(busy)return;if(footnote&&back>=0){goBack();return;}if(book!=null)shelf();else super.onBackPressed();}
 public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);if(book!=null&&!busy){save();if(panel!=null)panel.dismiss();render(offset);}}

 // Reserve the image's space before decoding so text below stays anchored.
 View illustration(String path,View recycled,int token){
  FrameLayout frame=recycled instanceof FrameLayout?(FrameLayout)recycled:new FrameLayout(this);
  frame.removeAllViews();frame.setPadding(0,dp(10),0,dp(10));
  Object request=new Object();frame.setTag(request);
  ZipFile archive=book.zip;
  try{
   ZipEntry entry=archive.getEntry(path);
   if(entry==null||entry.getSize()<0||entry.getSize()>12*1024*1024){
    frame.addView(label("插图缺失或超过 12 MiB",14,muted));return frame;
   }
   BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
   try(InputStream in=archive.getInputStream(entry)){BitmapFactory.decodeStream(in,null,opts);}
   if(!Book.safeImageDimensions(opts.outWidth,opts.outHeight)){
    frame.addView(label("插图尺寸超限或格式不支持",14,muted));return frame;
   }
   int w=Math.max(1,list.getWidth()-2*dp(margin));
   int h=Math.min(getResources().getDisplayMetrics().heightPixels*2,
       Math.max(1,Math.round((float)w*opts.outHeight/opts.outWidth)));
   opts.inSampleSize=Book.imageSampleSize(opts.outWidth,opts.outHeight,w,h);
   opts.inJustDecodeBounds=false;
   ImageView image=new ImageView(this);image.setContentDescription("书中插图");
   frame.addView(image,-1,h);
   io.execute(()->{
    if(epoch!=token)return;
    Bitmap decoded=null;
    try(InputStream in=archive.getInputStream(entry)){decoded=BitmapFactory.decodeStream(in,null,opts);}
    catch(Exception ignored){}
    Bitmap result=decoded;
    runOnUiThread(()->{
     if(epoch!=token||frame.getTag()!=request)return;
     if(result!=null)image.setImageBitmap(result);
     else frame.addView(label("插图读取失败",14,muted));
    });
   });
  }catch(Exception e){frame.addView(label("插图读取失败",14,muted));}
  return frame;
 }
 void render(int target){
  final org.json.JSONObject restore=pendingBookmark;pendingBookmark=null;
  final int selected=book.find(target);
  if(selected<0){toast("位置无效");return;}
  final int token=++epoch;locked=true;anchored=false;moving=false;
  screen();
  final boolean paging=mode()==2;
  final Pages pages=new Pages(this,token,paging);
  list=pages;list.setDivider(null);list.setVerticalScrollBarEnabled(false);list.setBackgroundColor(paper);list.setPadding(dp(margin),0,dp(margin),0);list.setOnScrollListener(new AbsListView.OnScrollListener(){public void onScrollStateChanged(AbsListView v,int state){if(v!=list||locked)return;moving=state!=SCROLL_STATE_IDLE;if(!moving)save();}public void onScroll(AbsListView v,int a,int b,int c){if(v==list&&moving&&!locked&&SystemClock.uptimeMillis()-last>2500)save();}});
  list.setSelector(new ColorDrawable(Color.TRANSPARENT));
  taps=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
   boolean stop;
   public boolean onDown(MotionEvent e){stop=moving;return true;}
   public boolean onSingleTapUp(MotionEvent e){
    if(stop||locked||epoch!=token)return false;
    int row=list.pointToPosition((int)e.getX(),(int)e.getY());
    if(row>=0&&(!paging||e.getY()<pages.boundary())){
     View child=list.getChildAt(row-list.getFirstVisiblePosition());
     if(child instanceof TextView){
      TextView tv=(TextView)child;
      int at=tv.getOffsetForPosition(e.getX()-child.getLeft(),e.getY()-child.getTop());
      if(at>=0&&tv.getText() instanceof Spanned){
       ClickableSpan[] links=((Spanned)tv.getText()).getSpans(at,at,ClickableSpan.class);
       if(links.length>0){
        if(paging)links[0].onClick(tv);
        return false;
       }
      }
     }
    }
    if(paging){
     float side=e.getX()/pages.getWidth();
     if(side<.32f)pages.turn(-1);else if(side>.68f)pages.turn(1);else menu();
     return true;
    }
    float part=e.getY()/list.getHeight();
    if(part>.30f&&part<.70f)menu();
    else {
     int line=Math.round(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,size,getResources().getDisplayMetrics())*spacing/100f);
     int distance=Math.max(list.getHeight()/2,list.getHeight()-line*3/2);
     list.smoothScrollBy(part<.30f?-distance:distance,200);
    }
    return false;
   }
  });

  // Every tap turns one page, even when two taps occur within the double-tap timeout.
  taps.setOnDoubleTapListener(null);
  list.setAdapter(new BaseAdapter(){
   public int getCount(){return book.rows.size();}
   public Object getItem(int p){return book.rows.get(p);}
   public long getItemId(int p){return p;}
   public int getViewTypeCount(){return 3;}
   public int getItemViewType(int p){
    Book.Row r=book.rows.get(p);return r.image!=null?2:r.level>0?1:0;
   }
   public View getView(int p,View old,ViewGroup parent){
    Book.Row r=book.rows.get(p);
    if(r.image!=null)return illustration(r.image,old,token);
    TextView t=(TextView)old;
    if(t==null){
     t=new TextView(Main.this);
     t.setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE);
     t.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
     t.setTextColor(ink);t.setTextSize(r.level>0?size+2:size);
     t.setTypeface(r.level>0?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
     t.setLineSpacing(0,spacing/125f);t.setIncludeFontPadding(true);
     t.setPadding(0,dp(r.level>0?20:6),0,dp(r.level>0?10:6));
    }
    t.scrollTo(0,0);
    try{String raw=book.read(p);if(book.encoding!=null&&raw.endsWith("\n"))raw=raw.substring(0,raw.length()-(raw.endsWith("\r\n")?2:1));
    if(r.marks==null||r.marks.isEmpty()){
     if(t.getMovementMethod()!=null)t.setMovementMethod(null);
     t.setClickable(false);t.setLongClickable(false);t.setFocusable(false);
     t.setText(raw);return t;
    }
    SpannableString text=new SpannableString(raw);if(r.marks!=null)for(Book.Mark m:r.marks){int a=Math.max(0,Math.min(raw.length(),m.a)),b=Math.max(a,Math.min(raw.length(),m.b));if(b<=a)continue;if(m.type.equals("em")||m.type.equals("i"))text.setSpan(new StyleSpan(Typeface.ITALIC),a,b,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);else if(m.type.equals("b")||m.type.equals("strong"))text.setSpan(new StyleSpan(Typeface.BOLD),a,b,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);else if(m.type.startsWith("@")){String target=m.type.substring(1);text.setSpan(new ClickableSpan(){public void onClick(View v){Integer row=book.links.get(target);if(row==null||row<0||row>=book.rows.size()){toast("无法定位该链接");return;}footnote=true;back=current();saveAt(back);render(book.rows.get(row).start);}public void updateDrawState(android.text.TextPaint paint){paint.setColor(accent);paint.setUnderlineText(true);}},a,b,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}}t.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());t.setText(text);}catch(Exception e){t.setText("读取失败");}return t;}
  });
  final ListView reader=list;
  FrameLayout surface=new FrameLayout(this);surface.addView(reader,-1,-1);
  marks=new Bookmarks(this);
  LinearLayout bookmarkBar=box(true);bookmarkBar.setPadding(dp(margin),0,dp(8),0);
  TextView caption=label("书签",12,muted);
  caption.setOnClickListener(v->marks.toggle());
  marks.noticeHost=surface;
  bookmarkBar.addView(marks.ribbon,new LinearLayout.LayoutParams(dp(44),-1));
  bookmarkBar.addView(caption,new LinearLayout.LayoutParams(dp(46),-1));
  page.addView(bookmarkBar,-1,dp(38));
  page.addView(surface,new LinearLayout.LayoutParams(-1,0,1));
  LinearLayout bar=box(true);bar.setPadding(dp(margin),0,dp(6),0);
  chapterLabel=label("",12,muted);chapterLabel.setSingleLine();chapterLabel.setEllipsize(TextUtils.TruncateAt.END);
  chapterLabel.setOnClickListener(v->{if(!locked){save();toc();}});
  bar.addView(chapterLabel,new LinearLayout.LayoutParams(0,-1,1));
  percentLabel=label("",12,muted);bar.addView(percentLabel);
  TextView settings=action("菜单",this::menu);settings.setTextSize(14);bar.addView(settings,-2,-1);
  page.addView(bar,-1,dp(paging?34:42));
  // Wait for real dimensions, including the resize when the keyboard closes.
  reader.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
   int attempts,previousWidth=-1;
   public boolean onPreDraw(){
    if(epoch!=token){reader.getViewTreeObserver().removeOnPreDrawListener(this);return true;}
    int available=reader.getWidth()-reader.getPaddingLeft()-reader.getPaddingRight();
    boolean shown=reader.getChildCount()>0&&reader.getFirstVisiblePosition()<=selected&&reader.getLastVisiblePosition()>=selected;
    if(available>0&&reader.getHeight()>0&&attempts<5&&(!shown||previousWidth!=available)){
     previousWidth=available;attempts++;
     int inner=target-book.rows.get(selected).start;
     int shift=0;
     boolean exact=restore!=null&&marks.geometry(reader).equals(restore.optString("geometry"));
     int first=exact?book.find(restore.optInt("first",-1)):-1;
     if(first>=0&&first<=selected)shift=-restore.optInt("top");
     else if(inner>0){
      View probe=reader.getAdapter().getView(selected,null,reader);
      if(probe instanceof TextView){
       probe.measure(View.MeasureSpec.makeMeasureSpec(available,View.MeasureSpec.EXACTLY),0);
       TextView text=(TextView)probe;
       Layout layout=text.getLayout();
       shift=layout.getLineTop(layout.getLineForOffset(Math.min(inner,text.length())))+(paging?text.getTotalPaddingTop():0);
      }
     }
     reader.setSelectionFromTop(first>=0&&first<=selected?first:selected,-shift);
     reader.requestLayout();
     return false;
    }
    if(available<=0||reader.getHeight()<=0)return true;
    reader.getViewTreeObserver().removeOnPreDrawListener(this);
    if(!shown){shelf();toast("未定位到正文，保留原进度");return true;}
    anchorIndex=reader.getFirstVisiblePosition();anchorTop=reader.getChildAt(0).getTop();anchored=true;
    offset=target;locked=false;saveAt(target);
    if(firstDisplay){firstDisplay=false;reader.post(()->{if(epoch==token)reportFullyDrawn();});}
    return true;
   }
  });
 }
 int mode(){return prefs.getInt("readingMode",2)==2?2:1;}
 void pageEdge(int direction){toast(direction>0?"已到书末":"已到开头");}
 void modeChoices(LinearLayout l){
  RadioGroup group=new RadioGroup(this);
  for(int i=1;i<=2;i++){
   RadioButton item=new RadioButton(this);item.setId(View.generateViewId());
   item.setText(i==1?"上下滚动":"左右翻页");item.setTextColor(ink);item.setTextSize(16);
   item.setButtonTintList(android.content.res.ColorStateList.valueOf(accent));
   item.setMinHeight(dp(48));item.setTag(i);group.addView(item);
   if(mode()==i)group.check(item.getId());
  }
  group.setOnCheckedChangeListener((g,k)->{
   if(k<0)return;
   int choice=(int)g.findViewById(k).getTag();
   prefs.edit().putInt("readingMode",choice).apply();
   if(book!=null){closePanel();render(offset);}
  });
  l.addView(group);
  l.addView(label("左右翻页时每次只看一页。左滑下一页，右滑上一页，也可轻点两侧。屏幕方向跟随系统。",13,muted));
 }
 void chooseMode(){
  closePanel();LinearLayout l=box(false);l.setPadding(dp(20),dp(12),dp(20),dp(16));
  LinearLayout top=box(true);weight(top,label("阅读方式",18,ink));top.addView(action("关闭",this::closePanel));l.addView(top);
  modeChoices(l);ScrollView wrap=new ScrollView(this);wrap.addView(l);showSheet(wrap,-2);
 }
 boolean onlineNav(LinearLayout l){return false;}
 void menu(){
  if(locked||panel!=null&&panel.isShowing())return;save();
  LinearLayout l=box(false);l.setPadding(dp(16),dp(12),dp(16),dp(10));
  LinearLayout header=box(true);l.addView(header);
  TextView title=label(prefs.getString(id+"name","栖读"),15,muted);
  title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);weight(header,title);
  if(back>=0)header.addView(action("回到原处",this::goBack));
  header.addView(action("书架",()->{closePanel();shelf();}));
  if(!onlineNav(l)&&book.chapters.length>0){
   int idx=book.chapterIndex(book.find(offset));
   LinearLayout nav=box(true);round(nav,card,14);l.addView(nav);
   for(int delta:new int[]{-1,0,1}){
    int to=idx+delta;
    TextView item=action(delta==0?"目录":delta<0?"上一章":"下一章",()->{
     if(delta==0)toc();else jumpTo(book.chapters[to]);
    });
    if(delta!=0&&(to<0||to>=book.chapters.length)){item.setEnabled(false);item.setAlpha(.38f);}
    weight(nav,item);
   }
  }
  LinearLayout options=box(true);l.addView(options);
  weight(options,action("书签",marks::show));
  weight(options,action("排版",this::typography));
  weight(options,action("翻页",this::chooseMode));

  weight(options,action(night?"日间":"夜间",()->{
   prefs.edit().putBoolean("night",!night).apply();closePanel();render(offset);
  }));

  ScrollView wrap=new ScrollView(this);wrap.addView(l);showSheet(wrap,-2);
 }
 void closePanel(){if(panel!=null){panel.dismiss();panel=null;}}
 void showSheet(View content,int height){
  panel=new Dialog(this);panel.setContentView(content);
  panel.setOnDismissListener(d->{if(panel==d)panel=null;});
  Window w=panel.getWindow();w.setBackgroundDrawable(new ColorDrawable(paper));w.setGravity(Gravity.BOTTOM);
  w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
  panel.show();w.setLayout(-1,height);
 }
 void change(String key,int n){
  prefs.edit().putInt(key,n).apply();render(offset);
 }
 void control(LinearLayout container,String title,String key,int initial,int min,int max,int step){
  LinearLayout row=box(true);container.addView(row,-1,dp(50));weight(row,label(title,16,ink));
  TextView val=label("",15,ink);val.setGravity(17);
  int[] value={initial};
  Runnable update=()->val.setText(key.equals("line")?String.format(Locale.ROOT,"%.2f",value[0]/100f):String.valueOf(value[0]));
  update.run();
  row.addView(action("－",()->{value[0]=Math.max(min,value[0]-step);update.run();change(key,value[0]);}));
  row.addView(val,dp(55),-1);
  row.addView(action("＋",()->{value[0]=Math.min(max,value[0]+step);update.run();change(key,value[0]);}));
 }
 void typography(){
  closePanel();LinearLayout l=box(false);l.setPadding(dp(22),dp(10),dp(22),dp(10));
  LinearLayout head=box(true);weight(head,label("字号与排版",18,ink));head.addView(action("恢复默认",()->{
   prefs.edit().remove("size").remove("margin").remove("line").remove("white").apply();closePanel();render(offset);typography();
  }));l.addView(head);
  control(l,"字号","size",size,14,34,1);control(l,"行距","line",spacing,130,220,5);control(l,"左右边距","margin",margin,8,42,2);
  LinearLayout colors=box(true);l.addView(colors);
  for(String colorName:new String[]{"纸色","纯白","夜间"}){
   TextView option=action(colorName,()->{
    SharedPreferences.Editor ed=prefs.edit().putBoolean("night",colorName.equals("夜间"));
    if(!colorName.equals("夜间"))ed.putBoolean("white",colorName.equals("纯白"));
    ed.apply();closePanel();render(offset);
   });
   if(colorName.equals(night?"夜间":white?"纯白":"纸色"))round(option,card,18);
   weight(colors,option);
  }
  ScrollView wrap=new ScrollView(this);wrap.addView(l);showSheet(wrap,-2);
  panel.getWindow().setDimAmount(.08f);
 }
 void toc(){
  closePanel();LinearLayout l=box(false);l.setGravity(Gravity.TOP);l.setPadding(dp(18),dp(14),dp(18),dp(10));
  LinearLayout head=box(true);l.addView(head);weight(head,label("目录   ·   "+book.toc.size(),19,ink));
  head.addView(action("关闭",()->{if(panel!=null)panel.cancel();}));
  EditText filter=new EditText(this);filter.setHint("输入章节名或编号");filter.setTextColor(ink);filter.setHintTextColor(muted);filter.setSingleLine();l.addView(filter,-1,dp(52));
  ListView nav=new ListView(this);nav.setDivider(null);l.addView(nav,new LinearLayout.LayoutParams(-1,0,1));
  TextView empty=label(book.toc.isEmpty()?"没有识别到章节标题":"没有匹配的章节",15,muted);l.addView(empty);nav.setEmptyView(empty);
  ArrayList<Integer> results=new ArrayList<>();int at=book.find(offset);
  BaseAdapter adapter=new BaseAdapter(){
   public int getCount(){return results.size();}
   public Integer getItem(int i){return results.get(i);}
   public long getItemId(int i){return getItem(i);}
   public View getView(int i,View old,ViewGroup parent){
    int row=getItem(i);TextView v=label(book.toc.get(row),16,ink);
    v.setMinHeight(dp(50));v.setPadding(dp(12),dp(8),dp(12),dp(8));
    if(row==activeChapter){round(v,card,12);v.setTextColor(accent);v.setTypeface(Typeface.DEFAULT_BOLD);}
    return v;
   }
  };
  nav.setAdapter(adapter);
  nav.setOnItemClickListener((parent,v,i,k)->{
   jumpTo(results.get(i));
  });
  Runnable fill=()->{
   String q=filter.getText().toString().trim().toLowerCase(Locale.ROOT);results.clear();activeChapter=-1;
   for(Map.Entry<Integer,String> entry:book.toc.entrySet()){
    if(entry.getKey()<=at)activeChapter=entry.getKey();
    if(entry.getValue().toLowerCase(Locale.ROOT).contains(q))results.add(entry.getKey());
   }
   adapter.notifyDataSetChanged();nav.setSelection(q.isEmpty()?Math.max(0,results.indexOf(activeChapter)-2):0);
  };
  filter.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int c){}public void onTextChanged(CharSequence s,int a,int b,int c){fill.run();}public void afterTextChanged(Editable e){}});
  fill.run();showSheet(l,-1);
  // The keyboard may resize the underlying ListView even after it closes.
  final int saved=offset,version=epoch;
  panel.setOnCancelListener(d->{if(epoch==version&&book!=null&&!isDestroyed())render(saved);});
 }
 int activeChapter;
}
