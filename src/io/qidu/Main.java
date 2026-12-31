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
 Runnable panelRefresh;
 ReaderStyle style;
 ReaderSettings settings;
 ReaderFonts fonts;
 ReaderThemes themes;
 final ReaderLayoutCache cache=new ReaderLayoutCache();
 int[] palette;
 String laidOut="",appliedImage="";
 final Handler layoutHandler=new Handler(Looper.getMainLooper());
 final Runnable reflow=()->{
  if(book==null||list==null||isDestroyed())return;
  reposition(offset);
 };
 void theme(){
  if(book==null){
   night=prefs.getBoolean("night",false);white=prefs.getBoolean("white",false);
   paper=color(night?"#1C2122":white?"#FFFFFF":"#F7F3E9");
   ink=color(night?"#D6D7CD":"#282F2B");accent=color(night?"#9CD6BC":"#225F50");
   muted=color(night?"#A7ADA9":"#646D65");card=color(night?"#2A3132":white?"#EEF4F1":"#EEE9DC");
  }else{
   palette=themes.colors(style);appliedImage="custom".equals(style.theme)?style.background:"";
   paper=palette[0];ink=palette[1];accent=palette[5];muted=palette[6];card=palette[7];
   night=Color.luminance(paper)<.35;white=paper==Color.WHITE;
   size=style.size;margin=style.margin;spacing=style.line;
   themes.watch(style,this::refreshColors);
  }
  getWindow().setStatusBarColor(paper);getWindow().setNavigationBarColor(paper);
  getWindow().getDecorView().setSystemUiVisibility(night?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
 }
 LinearLayout box(boolean row){
  LinearLayout l=new LinearLayout(this);l.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;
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
  personal=new PersonalLibrary(this);
  personal.syncLocal(root,prefs);
  settings=new ReaderSettings(prefs);fonts=new ReaderFonts(this);themes=new ReaderThemes(this);
  style=settings.load(null);
  io.execute(()->{File[] fs=root.listFiles();if(fs!=null)for(File f:fs)if(f.getName().startsWith("tmp"))remove(f);});
  shelf();
 }
 void remove(File dir){File[] files=dir.listFiles();if(files!=null)for(File f:files)f.delete();dir.delete();}
 void shelf(){
  layoutHandler.removeCallbacks(reflow);cache.clear();themes.watch(null,null);panelRefresh=null;
  navigation.remember();save();recordsBook=null;records=null;notes=null;
  epoch++;if(book!=null)book.close();book=null;marks=null;pendingBookmark=null;chapterLabel=percentLabel=null;taps=null;list=null;id=null;back=-1;footnote=false;locked=false;busy=false;
  prefs.edit().remove("active").commit();screen();
  LinearLayout body=box(false);body.setPadding(dp(22),dp(24),dp(22),dp(20));
  File[] fs=root.listFiles(f->f.getName().length()==64&&new File(f,"index").exists());
  if(fs==null||fs.length==0){
   FrameLayout home=new FrameLayout(this);page.addView(home,new LinearLayout.LayoutParams(-1,0,1));ScrollView empty=new ScrollGrip.Pane(this);empty.setFillViewport(true);home.addView(empty,-1,-1);empty.addView(body);body.setGravity(17);
   ImageView icon=new ImageView(this);icon.setImageDrawable(getApplicationInfo().loadIcon(getPackageManager()));body.addView(icon,dp(78),dp(78));
   TextView logo=label("栖读",32,accent);logo.setTypeface(Typeface.SERIF,Typeface.BOLD);logo.setGravity(Gravity.CENTER);body.addView(logo);
   TextView subtitle=label("把喜欢的书，留在手边",15,muted);subtitle.setGravity(Gravity.CENTER);body.addView(subtitle);
   importButton(body,36);localReadingButton(body);
   TextView tip=label("会保存一份本地副本，卸载前请保留原书",12,muted);tip.setGravity(17);body.addView(tip);extras(body);homeSettingsButton();return;
  }
  Arrays.sort(fs,(a,b)->Long.compare(prefs.getLong(b.getName()+"time",0),prefs.getLong(a.getName()+"time",0)));
  FrameLayout home=new FrameLayout(this);page.addView(home,new LinearLayout.LayoutParams(-1,0,1));ScrollView scroll=new ScrollGrip.Pane(this);home.addView(scroll,-1,-1);body.setPadding(dp(22),dp(24),dp(22),dp(20));scroll.addView(body);
  LinearLayout header=box(true);body.addView(header);TextView logo=label("栖读",30,accent);logo.setTypeface(Typeface.SERIF,Typeface.BOLD);weight(header,logo);shelfActions(header,body);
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
   item.setOnLongClickListener(v->{new AlertDialog.Builder(this).setTitle("移出《"+name+"》？").setMessage("会删除应用内副本、进度、书签、高亮和笔记。请先导出需要的笔记，原文件不受影响。").setNegativeButton("取消",null).setPositiveButton("移出",(d,w)->{
    remove(f);if(personal!=null)personal.remove(k);
    SharedPreferences.Editor ed=prefs.edit();for(String key:prefs.getAll().keySet())if(key.startsWith(k))ed.remove(key);ed.commit();shelf();
   }).show();return true;});body.addView(item,-1,-2);
  }
  homeSettingsButton();
 }
 static final String RELEASES="https://github.com/George01230123/QiduReader-Android/releases/";
 static final String FULL_APK=RELEASES+"download/v0.4.2/QiduReader-Full-0.4.2.apk";
 String edition(){return "Lite · 离线版";}
 void openLibrary(){if(personal==null){toast("书库尚未准备好");return;}new PersonalLibraryPanel(this).show();}
 void openLibraryEntry(PersonalLibrary.Entry entry){
  if(PersonalLibrary.KIND_LOCAL.equals(entry.kind))open(entry.id);else toast("在线书籍请在 Full 版本中打开");
 }
 void applyLibraryMetadata(PersonalLibrary.Entry entry,String title,String author,String description){
  if(entry!=null&&PersonalLibrary.KIND_LOCAL.equals(entry.kind)&&title!=null&&!title.isEmpty())
   prefs.edit().putString(entry.id+"name",title).apply();
 }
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
  TextView libraryButton=action("书库",this::openLibrary);round(libraryButton,accent,22);libraryButton.setTextColor(paper);
  dock.addView(libraryButton,dp(84),dp(48));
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
  l.addView(action("法律免责声明",this::showDisclaimer));
  updateSettings(l);
  ScrollView wrap=new ScrollGrip.Pane(this);wrap.addView(l);showSheet(wrap,-2);
 }
 void showDisclaimer(){
  SpannableStringBuilder text=new SpannableStringBuilder();
  try(BufferedReader reader=new BufferedReader(new InputStreamReader(getAssets().open("DISCLAIMER.md"),java.nio.charset.StandardCharsets.UTF_8))){
   String line;
   while((line=reader.readLine())!=null){
    if(line.startsWith("# "))continue;
    boolean heading=line.startsWith("## ");
    if(heading)line=line.substring(3);
    if(line.startsWith("- "))line="• "+line.substring(2);
    int start=text.length();
    String[] pieces=line.split("\\*\\*",-1);
    for(int i=0;i<pieces.length;i++){
     int at=text.length();text.append(pieces[i]);
     if(i%2==1)text.setSpan(new StyleSpan(Typeface.BOLD),at,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    if(heading){
     text.setSpan(new StyleSpan(Typeface.BOLD),start,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
     text.setSpan(new RelativeSizeSpan(1.12f),start,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    text.append('\n');
   }
  }catch(IOException error){toast("无法读取声明，请查看项目仓库的 DISCLAIMER.md");return;}
  AlertDialog dialog=new AlertDialog.Builder(this).setTitle("法律免责声明与使用须知")
      .setMessage(text).setPositiveButton("关闭",null).show();
  TextView message=dialog.findViewById(android.R.id.message);
  if(message!=null){message.setTextIsSelectable(true);message.setLineSpacing(dp(2),1.08f);}
 }
 void updateSettings(LinearLayout panel){
  panel.addView(label("应用更新",16,ink));panel.addView(label("Lite 仅供离线阅读。想导入书源，请安装 Full，两个版本的书架独立。",13,muted));
  panel.addView(action("下载 Full 书源版",()->openReleasePage(FULL_APK)));
  panel.addView(action("在浏览器中检查新版",()->openReleasePage("https://github.com/George01230123/QiduReader-Android/releases/latest")));
 }
 void openReleasePage(String link){
  try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(link)));}catch(Exception e){toast("未找到可打开链接的应用");}
 }
 void importButton(LinearLayout body,int margin){
  TextView start=action("＋  导入 TXT / EPUB",this::pick);round(start,accent,26);start.setTextColor(paper);
  LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(238),dp(54));
  lp.gravity=Gravity.CENTER_HORIZONTAL;lp.topMargin=dp(margin);body.addView(start,lp);
 }
 void shelfActions(LinearLayout header,LinearLayout body){header.addView(action("＋ 导入",this::pick));}
 void localReadingButton(LinearLayout body){}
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
   long now=System.currentTimeMillis();
   prefs.edit().putString(k+"name",name).putString(k+"format",b.encoding==null?"EPUB":"TXT").putLong(k+"time",now).commit();
   if(personal!=null)personal.registerLocal(k,name,b.encoding==null?"EPUB":"TXT",dest,now);
   count[0]++;return k;
  }finally{remove(tmp);}
 }
 protected void onActivityResult(int req,int result,Intent data){
  super.onActivityResult(req,result,data);
  if(req==87){
   if(result==RESULT_OK&&data!=null&&notes!=null)notes.exportResult(data.getData());
   return;
  }
  if(req==83){fonts.result(req,result,data);return;}
  if(req>=84&&req<=86){themes.result(req,result,data);return;}
  if(result!=RESULT_OK||data==null||req!=7)return;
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
 ReaderRecords records;
 ReaderNotes notes;
 PersonalLibrary personal;
 final ReaderNavigation navigation=new ReaderNavigation(this);
 String libraryBookId(){return id;}
 String readerTitle(){return prefs.getString(id+"name",book.name);}
 boolean onlineChapter(){return false;}
 private Book recordsBook;
 void bindRecords(){
  if(recordsBook==book&&records!=null)return;
  recordsBook=book;
  records=new ReaderRecords(this);
  notes=new ReaderNotes(this);
 }
 org.json.JSONObject pendingBookmark;
 String bookmarkGroup(){return id;}
 void jumpBookmark(org.json.JSONObject mark){
  if(!id.equals(mark.optString("id"))){toast("此记录不属于当前章节");return;}
  int dest=records.resolve(mark);
  if(book.find(dest)<0){toast("正文已变化，未找到原位置");return;}
  navigation.remember();back=current();footnote=false;pendingBookmark=mark;closePanel();render(dest);
 }
 File bookDir(String k){return new File(root,k);}
 CharSequence displayHeading(CharSequence raw){return raw;}
 Book openBook(String key)throws Exception{return Book.open(bookDir(key));}
 void open(String k){
  if(busy)return;waiting("正在打开…");prefs.edit().remove("active").commit();
  io.execute(()->{
   try{
    Book b=openBook(k);
    runOnUiThread(()->{
     if(isDestroyed()){b.close();return;}
     busy=false;book=b;id=k;offset=prefs.getInt(k+"pos",0);
     if(pendingBookmark!=null&&k.equals(pendingBookmark.optString("id"))){
      bindRecords();
      int dest=records.resolve(pendingBookmark);
      if(b.find(dest)>=0)offset=dest;
      else{pendingBookmark=null;toast("未找到原文，已返回章节阅读进度");}
     }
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
  navigation.jump(book.rows.get(row).start);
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
  String name=chapter(i),percent=(position==book.length-1&&position>0?100:100L*position/book.length)+"%";
  if(chapterLabel!=null){
   if(book.chapterIndex(i)<0)name=prefs.getString(id+"name",name);
   if(!TextUtils.equals(chapterLabel.getText(),name))chapterLabel.setText(name);
   if(!TextUtils.equals(percentLabel.getText(),percent))percentLabel.setText(percent);
  }
  SharedPreferences.Editor e=prefs.edit().putInt(id+"pos",position).putString(id+"desc",chapter(i)+"   ·   "+percent).putString(id+"resource",row.source).putString(id+"encoding",book.encoding);
  try{String s=book.read(i);int a=Math.max(0,Math.min(s.length(),position-row.start));e.putString(id+"quote",s.substring(a,Math.min(s.length(),a+32)));}catch(Exception ignored){}
  e.apply();
  long now=System.currentTimeMillis();
  if(personal!=null)personal.updateProgress(libraryBookId(),(int)Math.min(10000,Math.max(0,10000L*position/Math.max(1,book.length))),now);
  last=SystemClock.uptimeMillis();
 }
 protected void onPause(){if(list instanceof Pages)((Pages)list).motion.stopAuto();navigation.remember();save();super.onPause();}
 protected void onResume(){super.onResume();if(list instanceof Pages)((Pages)list).motion.schedule();if(themes!=null)themes.update();}
 protected void onDestroy(){layoutHandler.removeCallbacksAndMessages(null);cache.clear();themes.close();epoch++;if(panel!=null)panel.dismiss();if(book!=null)book.close();if(personal!=null)personal.close();super.onDestroy();}
 public void onBackPressed(){if(busy)return;if(footnote&&back>=0){goBack();return;}if(book!=null)shelf();else super.onBackPressed();}
 public void onConfigurationChanged(Configuration c){
  super.onConfigurationChanged(c);
  if(book==null||busy)return;
  if(viewportWidth==c.screenWidthDp&&viewportHeight==c.screenHeightDp){
   themes.update();return;
  }
  save();closePanel();render(offset);
 }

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
   int w=contentWidth();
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
  layoutHandler.removeCallbacks(reflow);
  viewportWidth=getResources().getConfiguration().screenWidthDp;viewportHeight=getResources().getConfiguration().screenHeightDp;
  bindRecords();
  style=settings.load(bookmarkGroup());
  laidOut=style.geometry();
  cache.reset(book,layoutKey());

  final org.json.JSONObject restore=pendingBookmark;pendingBookmark=null;
  final int selected=book.find(target);
  if(selected<0){toast("位置无效");return;}
  final int token=++epoch;locked=true;anchored=false;moving=false;
  screen();
  final boolean paging=mode()==2;
  final Pages pages=new Pages(this,token,paging);
  list=pages;list.setDivider(null);list.setVerticalScrollBarEnabled(false);list.setBackgroundColor(Color.TRANSPARENT);list.setOnScrollListener(new AbsListView.OnScrollListener(){public void onScrollStateChanged(AbsListView v,int state){if(v!=list||locked)return;moving=state!=SCROLL_STATE_IDLE;if(!moving){save();cache.warm(Main.this);}}public void onScroll(AbsListView v,int a,int b,int c){if(v==list&&moving&&!locked&&SystemClock.uptimeMillis()-last>2500)save();}});
  list.setSelector(new ColorDrawable(Color.TRANSPARENT));
  taps=pages.motion.detector();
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
    TextView t=old==null?new TextView(Main.this):(TextView)old;
    int width=contentWidth();
    ReaderTypography.bind(Main.this,t,r.level>0,width);
    t.setTag(p);t.scrollTo(0,0);
    try{
    cache.width(width);
    CharSequence raw=cache.text(book,p,r.level>0?0:ReaderTypography.indent(Main.this,t,width),r.level>0?0:dp(style.paragraph));
    if(p==0)raw=displayHeading(raw);
    if(records.hasHighlights(p)){
     SpannableString decorated=new SpannableString(raw);
     records.paint(decorated,p);raw=decorated;
    }
    if(r.marks==null||r.marks.isEmpty()){
     if(t.getMovementMethod()!=null)t.setMovementMethod(null);
     t.setClickable(false);t.setLongClickable(false);t.setFocusable(false);
     t.setText(raw);return t;
    }
    SpannableString text=new SpannableString(raw);if(r.marks!=null)for(Book.Mark m:r.marks){int a=Math.max(0,Math.min(raw.length(),m.a)),b=Math.max(a,Math.min(raw.length(),m.b));if(b<=a)continue;if(m.type.equals("em")||m.type.equals("i"))text.setSpan(new StyleSpan(Typeface.ITALIC),a,b,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);else if(m.type.equals("b")||m.type.equals("strong"))text.setSpan(new StyleSpan(Typeface.BOLD),a,b,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);else if(m.type.startsWith("@")){String target=m.type.substring(1);text.setSpan(new ClickableSpan(){public void onClick(View v){Integer row=book.links.get(target);if(row==null||row<0||row>=book.rows.size()){toast("无法定位该链接");return;}navigation.remember();footnote=true;back=current();saveAt(back);render(book.rows.get(row).start);}public void updateDrawState(android.text.TextPaint paint){paint.setColor(accent);paint.setUnderlineText(true);}},a,b,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}}t.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());t.setText(text);}catch(Exception e){t.setText("读取失败");}return t;}
  });
  final ListView reader=list;
  FrameLayout surface=new FrameLayout(this);themes.apply(surface,style);surface.addView(reader,-1,-1);configureViewport();
  marks=new Bookmarks(this);
  LinearLayout bookmarkBar=box(true);bookmarkBar.setPadding(dp(2),0,dp(8),0);
  View exitReader=new View(this){
   final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
   final Path arrow=new Path();
   @Override protected void onDraw(Canvas canvas){
    float x=getWidth()*.48f,y=getHeight()*.5f;
    pen.setColor(muted);pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(dp(2));
    pen.setStrokeCap(Paint.Cap.ROUND);pen.setStrokeJoin(Paint.Join.ROUND);
    arrow.reset();arrow.moveTo(x+dp(4),y-dp(8));arrow.lineTo(x-dp(4),y);arrow.lineTo(x+dp(4),y+dp(8));
    canvas.drawPath(arrow,pen);
   }
  };
  exitReader.setTag("exit-reader");
  exitReader.setContentDescription("退出阅读，返回书架");exitReader.setFocusable(true);
  android.util.TypedValue ripple=new android.util.TypedValue();
  if(getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless,ripple,true)&&ripple.resourceId!=0)
   exitReader.setBackgroundResource(ripple.resourceId);
  exitReader.setOnClickListener(v->{if(!busy&&!locked&&book!=null)shelf();});
  bookmarkBar.addView(exitReader,new LinearLayout.LayoutParams(dp(48),-1));
  TextView caption=label("书签",12,muted);
  caption.setOnClickListener(v->marks.toggle());
  marks.noticeHost=surface;
  bookmarkBar.addView(marks.ribbon,new LinearLayout.LayoutParams(dp(38),-1));
  bookmarkBar.addView(caption,new LinearLayout.LayoutParams(dp(46),-1));
  page.addView(bookmarkBar,-1,dp(48));
  page.addView(surface,new LinearLayout.LayoutParams(-1,0,1));
  LinearLayout bar=box(true);bar.setPadding(dp(margin),0,dp(6),0);
  chapterLabel=label("",12,muted);chapterLabel.setSingleLine();chapterLabel.setEllipsize(TextUtils.TruncateAt.END);
  chapterLabel.setOnClickListener(v->{if(!locked){save();toc();}});
  bar.addView(chapterLabel,new LinearLayout.LayoutParams(0,-1,1));
  percentLabel=label("",12,muted);percentLabel.setOnClickListener(v->navigation.show());bar.addView(percentLabel);
  TextView settings=action("菜单",this::menu);settings.setTextSize(14);bar.addView(settings,-2,-1);
  page.addView(bar,-1,dp(paging?34:42));
  locate(target,restore,reader,token,paging);
 }
 String layoutKey(){
  return laidOut+"/"+getResources().getConfiguration().fontScale+"/"+getResources().getDisplayMetrics().widthPixels+"/"+getResources().getDisplayMetrics().heightPixels+"/"+mode();
 }
 int contentWidth(){
  int width=list!=null?list.getWidth():0;
  if(width<=0)width=getResources().getDisplayMetrics().widthPixels;
  return Math.max(1,width-(list==null?0:list.getPaddingLeft()+list.getPaddingRight()));
 }
 int side(int width){
  int min=Math.min(width,Math.max(dp(100),Math.round(size*getResources().getDisplayMetrics().scaledDensity*4)));
  return Math.max(0,Math.min((width-min)/2,dp(margin)+Math.max(0,width-2*dp(margin))*(100-style.width)/200));
 }
 void configureViewport(){
  int width=list.getWidth()>0?list.getWidth():getResources().getDisplayMetrics().widthPixels;
  int pad=side(width);
  list.setPadding(pad,0,pad,0);
  FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)list.getLayoutParams();
  int h=page.getHeight()>0?page.getHeight():getResources().getDisplayMetrics().heightPixels;
  lp.topMargin=lp.bottomMargin=Math.min(dp(style.vertical),Math.max(0,(h-dp(214))/2));
  list.setLayoutParams(lp);
 }
 int layoutRevision,viewportWidth,viewportHeight;
 void reposition(int target){
  if(book.find(target)<0)return;
  locked=true;anchored=false;moving=false;
  laidOut=style.geometry();cache.reset(book,layoutKey());
  configureViewport();
  ((Pages)list).resetHistory();
  list.invalidateViews();
  locate(target,null,list,epoch,mode()==2);
 }
 void locate(int target,org.json.JSONObject restore,ListView reader,int token,boolean paging){
  final int selected=book.find(target),revision=++layoutRevision;
  // Wait for real dimensions, including the resize when the keyboard closes.
  reader.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
   int attempts,previousWidth=-1;
   public boolean onPreDraw(){
    if(epoch!=token||revision!=layoutRevision){reader.getViewTreeObserver().removeOnPreDrawListener(this);return true;}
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
       TextView text=(TextView)probe;
       Layout layout=cache.layout(selected,available-text.getPaddingLeft());
       if(layout==null){
        probe.measure(View.MeasureSpec.makeMeasureSpec(available,View.MeasureSpec.EXACTLY),0);
        layout=text.getLayout();
       }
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
    offset=target;locked=false;saveAt(target);cache.warm(Main.this);
    if(firstDisplay){firstDisplay=false;reader.post(()->{if(epoch==token)reportFullyDrawn();});}
    return true;
   }
  });
 }
 int mode(){int n=ReaderMotion.choice(this);return n==ReaderMotion.SCROLL||n==ReaderMotion.AUTO?1:2;}
 void pageEdge(int direction){toast(direction>0?"已到书末":"已到开头");}
 void modeChoices(LinearLayout l){ReaderMotion.choices(this,l);}
 @Override public boolean dispatchKeyEvent(KeyEvent e){
  if(list instanceof Pages&&((Pages)list).motion.volume(e))return true;
  return super.dispatchKeyEvent(e);
 }
 void chooseMode(){
  closePanel();LinearLayout l=box(false);l.setPadding(dp(20),dp(12),dp(20),dp(16));
  LinearLayout top=box(true);weight(top,label("阅读方式",18,ink));top.addView(action("关闭",this::closePanel));l.addView(top);
  modeChoices(l);ScrollView wrap=new ScrollGrip.Pane(this);wrap.addView(l);showSheet(wrap,-2);
 }
 boolean onlineNav(LinearLayout l){return false;}
 void menu(){
  if(locked||panel!=null&&panel.isShowing())return;save();
  LinearLayout l=box(false);l.setPadding(dp(16),dp(12),dp(16),dp(10));
  LinearLayout header=box(true);l.addView(header);
  TextView title=label(prefs.getString(id+"name","栖读"),15,muted);
  title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);weight(header,title);
  if(back>=0)header.addView(action("回到原处",this::goBack));
  else if(navigation.previous()!=null)header.addView(action("回到原处",navigation::returnToLast));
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
  weight(options,action("笔记",()->notes.show("note")));
  weight(options,action("高亮",()->notes.show("highlight")));
  weight(options,action("进度",navigation::show));
  LinearLayout tools=box(true);l.addView(tools);
  weight(tools,action("主题",()->new ReaderStylePanel(this).showThemes()));
  weight(tools,action("排版",this::typography));
  weight(tools,action("翻页",this::chooseMode));
  weight(tools,action("更多设置",()->{closePanel();homeSettings();}));

  weight(tools,action(night?"日间":"夜间",()->{
   if(!night)prefs.edit().putString("lastDay",style.theme).apply();
   style.theme=night?prefs.getString("lastDay","paper"):"night";
   if(night&&Color.luminance(ReaderThemes.palette(style,style.theme)[0])<.35)style.theme="paper";
   style.auto="off";closePanel();styleChanged();
  }));

  ScrollView wrap=new ScrollGrip.Pane(this);wrap.addView(l);showSheet(wrap,-2);
 }
 void closePanel(){panelRefresh=null;if(panel!=null){panel.dismiss();panel=null;}}
 void showSheet(View content,int height){
  panel=new Dialog(this);panel.setContentView(content);
  panel.setOnDismissListener(d->{if(panel==d)panel=null;});
  Window w=panel.getWindow();w.setBackgroundDrawable(new ColorDrawable(paper));w.setGravity(Gravity.BOTTOM);
  w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
  panel.show();w.setLayout(-1,height);
 }
 void typography(){
  if(!locked){offset=current();saveAt(offset);}
  new ReaderStylePanel(this).show();
 }
 void styleChanged(){
  if(book==null||list==null)return;
  settings.save(bookmarkGroup(),style);
  // The saved offset predates the first slider callback. Do not sample transitional lines.
  if(!Arrays.equals(palette,themes.colors(style))||"custom".equals(style.theme)||!appliedImage.isEmpty())refreshColors();
  else{size=style.size;margin=style.margin;spacing=style.line;themes.watch(style,this::refreshColors);}
  layoutHandler.removeCallbacks(reflow);
  if(!laidOut.equals(style.geometry()))layoutHandler.postDelayed(reflow,40);
 }
 void refreshColors(){
  if(book==null||list==null)return;
  theme();page.setBackgroundColor(paper);if(list.getParent() instanceof View)themes.apply((View)list.getParent(),style);
  for(int i=0;i<list.getChildCount();i++){
   int index=i+list.getFirstVisiblePosition();
   if(index>=book.rows.size())continue;
   View v=list.getChildAt(i);
   if(v instanceof TextView){
    TextView t=(TextView)v;t.setTextColor(book.rows.get(index).level>0?palette[2]:ink);
    t.setHighlightColor(palette[4]);t.invalidate();
   }
  }
  if(panelRefresh!=null)panelRefresh.run();
  marks.ribbon.invalidate();
  for(int j:new int[]{0,2}){
   LinearLayout bar=(LinearLayout)page.getChildAt(j);
   if(bar==null)continue;
   for(int k=0;k<bar.getChildCount();k++){
    View v=bar.getChildAt(k);
    if(v instanceof TextView)((TextView)v).setTextColor(j==2&&k==2?accent:muted);
    else v.invalidate();
   }
  }
 }
 void preview(LinearLayout area){
  themes.apply(area,style);
  int width=area.getWidth()>0?area.getWidth():Math.max(dp(100),getResources().getDisplayMetrics().widthPixels-dp(28));
  int x=side(width),y=dp(style.vertical);
  area.setPadding(x,y,x,y);
  TextView heading=new TextView(this),body=new TextView(this);
  ReaderTypography.bind(this,heading,true,width-2*x);
  heading.setPadding(0,dp(3),0,dp(3));heading.setText("山间来信");
  ReaderTypography.bind(this,body,false,width-2*x);
  body.setText(ReaderTypography.format("风穿过松林，灯火初明。\n翻开书页，故事从这里开始。",false,ReaderTypography.indent(this,body,width-2*x),dp(style.paragraph)));
  area.addView(heading,-1,-2);area.addView(body,-1,-2);
 }
 void selectText(TextView source,float x,float y){notes.select(source,x,y);}
 @Override public void onTrimMemory(int level){
  super.onTrimMemory(level);
  if(level>=TRIM_MEMORY_RUNNING_LOW){
   if(list instanceof Pages)((Pages)list).transition.clear();
   cache.clear();if(book!=null)cache.reset(book,layoutKey());
   if(themes!=null)themes.trim();
  }
 }
 void toc(){
  closePanel();LinearLayout l=box(false);l.setGravity(Gravity.TOP);l.setPadding(dp(18),dp(14),dp(18),dp(10));
  LinearLayout head=box(true);l.addView(head);weight(head,label("目录   ·   "+book.toc.size(),19,ink));
  head.addView(action("关闭",()->{if(panel!=null)panel.cancel();}));
  EditText filter=new EditText(this);filter.setHint("输入章节名或编号");filter.setTextColor(ink);filter.setHintTextColor(muted);filter.setSingleLine();l.addView(filter,-1,dp(52));
  ListView nav=new ScrollGrip.Rows(this);nav.setDivider(null);l.addView(nav,new LinearLayout.LayoutParams(-1,0,1));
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
   int ordinal=0;
   for(Map.Entry<Integer,String> entry:book.toc.entrySet()){
    if(entry.getKey()<=at)activeChapter=entry.getKey();
    if(ReaderNavigation.matches(entry.getValue(),++ordinal,q))results.add(entry.getKey());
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
