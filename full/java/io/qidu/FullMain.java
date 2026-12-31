// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.text.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

import okhttp3.HttpUrl;
import io.qidu.Library.Catalog;

public final class FullMain extends Main {
    static final int SOURCE_FILE_LIMIT=RuleStream.MAX_PREVIEW;
    static final String TICKMAO_GITHUB_RAW="https://raw.githubusercontent.com/tickmao/Novel/master/sources/legado/full.json";
    Library library;
    DownloadQueue downloadQueue;
    Catalog currentBook,localCatalog;
    int selected;
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    volatile int request;
    volatile TextView runningStatus;
    final Set<Source.CallGroup> activeCallGroups=ConcurrentHashMap.newKeySet();
    Future<?> task;
    final Handler updateHandler=new Handler(Looper.getMainLooper());
    boolean updateBusy,autoQueued;
    String activeRepositoryUrl="";
    String activeRepositoryFetchUrl="";
    interface Job<T>{T run()throws Exception;}
    interface Done<T>{void show(T t)throws Exception;}

    @Override public void onCreate(Bundle state){
        DownloadApp app=(DownloadApp)getApplication();
        app.initialize();library=app.library;downloadQueue=app.queue;
        super.onCreate(state);
        io.execute(()->syncPersonalOnlineLibrary());
        if(getIntent().getBooleanExtra("showSources",false))manage();
    }
    @Override protected void onDestroy(){if(batch!=null)batch.stop();nearby.clear();request++;updateHandler.removeCallbacksAndMessages(null);worker.shutdownNow();for(Source.CallGroup calls:activeCallGroups)calls.cancel();activeCallGroups.clear();super.onDestroy();}
    @Override protected void onResume(){
        super.onResume();
        if(library==null||autoQueued||!prefs.getBoolean("automaticUpdateCheck",false))return;
        long last=prefs.getLong("automaticUpdateLastCheck",0);
        if(System.currentTimeMillis()-last<24L*60*60*1000)return;
        autoQueued=true;
        updateHandler.postDelayed(()->{
            autoQueued=false;
            if(hasWindowFocus()&&!isFinishing()&&!isDestroyed()&&!busy&&book==null&&prefs.getBoolean("automaticUpdateCheck",false)
                &&System.currentTimeMillis()-prefs.getLong("automaticUpdateLastCheck",0)>=86400000L)checkUpdates(false);
        },1800);
    }
    boolean fullBuild(){return BuildConfig.APPLICATION_ID.endsWith(".full");}
    UpdateInfo fetchUpdate()throws Exception{
        String body=Source.fetch(Source.url("https://api.github.com/repos/George01230123/QiduReader-Android/releases?per_page=20",null),524288);
        return UpdateInfo.best(new JSONArray(body),BuildConfig.VERSION_NAME,fullBuild());
    }
    void showUpdate(UpdateInfo update,boolean manual){
        if(isFinishing()||isDestroyed()||book!=null)return;
        if(update==null){
            if(manual)new AlertDialog.Builder(this).setTitle("已是最新版").setMessage("当前版本 "+BuildConfig.VERSION_NAME)
                .setPositiveButton("知道了",null).show();
            else toast("栖读已是最新版");
            return;
        }
        new AlertDialog.Builder(this).setTitle("发现 Full 新版本 "+update.version)
            .setMessage("请下载文件名含 Full 的 APK。安装前可在 GitHub 查看版本说明。")
            .setNegativeButton("稍后",null).setNeutralButton("版本说明",(d,w)->openReleasePage(update.url)).setPositiveButton("下载 Full", (d,w)->openReleasePage(update.download)).show();
    }
    void checkUpdates(boolean manual){
        if(updateBusy)return;
        prefs.edit().putLong("automaticUpdateLastCheck",System.currentTimeMillis()).apply();
        updateBusy=true;
        if(manual){
            run("检查更新",this::fetchUpdate,u->{updateBusy=false;showUpdate(u,true);});
            if(panel!=null)panel.setOnDismissListener(d->{if(panel==d)panel=null;updateBusy=false;});
            return;
        }
        Source.CallGroup calls=new Source.CallGroup();activeCallGroups.add(calls);
        worker.execute(()->{
            Source.enterCallGroup(calls);
            try{
                UpdateInfo update=null;Exception failure=null;
                try{update=fetchUpdate();}catch(Exception e){failure=e;}
                UpdateInfo found=update;boolean failed=failure!=null;
                runOnUiThread(()->{
                    updateBusy=false;
                    if(!failed&&found!=null&&hasWindowFocus()&&!busy&&book==null&&!isFinishing()&&!isDestroyed()&&prefs.getBoolean("automaticUpdateCheck",false))showUpdate(found,false);
                });
            }finally{Source.leaveCallGroup(calls);activeCallGroups.remove(calls);}
        });
    }
    @Override void updateSettings(LinearLayout panel){
        panel.addView(label("应用更新",16,ink));
        Switch automatic=new Switch(this);automatic.setText("自动检查新版（每 24 小时一次）");automatic.setTextColor(ink);
        automatic.setChecked(prefs.getBoolean("automaticUpdateCheck",false));panel.addView(automatic);
        automatic.setOnCheckedChangeListener((button,enabled)->{
            if(!enabled){prefs.edit().putBoolean("automaticUpdateCheck",false).apply();return;}
            if(prefs.getBoolean("automaticUpdateCheck",false))return;
            automatic.setChecked(false);
            new AlertDialog.Builder(this).setTitle("开启自动检查？")
                .setMessage("每 24 小时会向 GitHub 查询公开版本号。GitHub 会收到网络连接信息。更新需要你打开下载页并确认安装。")
                .setNegativeButton("取消",null).setPositiveButton("开启",(d,w)->{
                    prefs.edit().putBoolean("automaticUpdateCheck",true).remove("automaticUpdateLastCheck").apply();
                    automatic.setChecked(true);checkUpdates(true);
                }).show();
        });
        panel.addView(action("现在检查更新",()->checkUpdates(true)));
        panel.addView(label("不会静默下载或安装。离线 Lite 版仍不联网。",13,muted));
    }
    void syncPersonalOnlineLibrary(){
        try{
            for(String bid:library.books()){
                Library.Catalog c=library.load(bid);
                int downloaded=0;
                for(String chapter:c.ids)if(library.cached(chapter))downloaded++;
                personal.registerOnline(c.id,c.title,c.author,c.cover,c.intro,c.sourceId,c.url,c.ids.size(),downloaded,
                    library.db.getLong("time:"+c.id,0));
            }
        }catch(Exception ignored){}
    }
    @Override String libraryBookId(){return currentBook==null?super.libraryBookId():currentBook.id;}
    @Override void openLibraryEntry(PersonalLibrary.Entry entry){
        if(PersonalLibrary.KIND_LOCAL.equals(entry.kind)){super.openLibraryEntry(entry);return;}
        String k=library.str("last:"+entry.id);
        if(!k.isEmpty()&&library.cached(k)){open(k);return;}
        loadCatalog(entry.id);
    }
    @Override void applyLibraryMetadata(PersonalLibrary.Entry entry,String title,String author,String description){
        super.applyLibraryMetadata(entry,title,author,description);
        if(entry!=null&&PersonalLibrary.KIND_ONLINE.equals(entry.kind)){
            try{library.renameCatalog(entry.id,title);library.db.edit().putString("title:"+entry.id,title).apply();}
            catch(Exception e){toast("目录标题已保存到个人书库，在线目录文件未更新");}
        }
    }
    @Override File bookDir(String k){return k.startsWith("web_")?new File(library.root,k):super.bookDir(k);}
    @Override void open(String k){
        if(!k.startsWith("web_")||currentBook!=null&&currentBook.ids.contains(k)){super.open(k);return;}
        if(!k.matches("web_[0-9a-f]{32}_web_[0-9a-f]{32}")){shelf();return;}
        shelf();
        run("恢复章节",()->library.load(k.substring(0,36)),c->{
            int i=c.ids.indexOf(k);
            if(i<0||!library.cached(k))throw new Source.Invalid("目录已变更，请从在线书架选择章节");
            startChapter(c,i,k);
        });
    }
    private final NearbyChapters nearby=new NearbyChapters();
    @Override CharSequence displayHeading(CharSequence raw){
        Catalog c=currentBook;
        if(c!=null&&selected>=0&&selected<c.ids.size()&&c.ids.get(selected).equals(id)
            &&c.rows.optJSONObject(selected).has("originalName"))
            return NumberReview.heading(raw,BookAudit.original(c,selected),c.name(selected));
        return raw;
    }
    @Override Book openBook(String key)throws Exception{
        if(!key.startsWith("web_"))return super.openBook(key);
        Book opened=nearby.take(key,bookDir(key));
        if(opened==null)opened=super.openBook(key);
        Catalog current=currentBook;
        Integer pos=current==null?null:current.positions.get(key);
        if(pos!=null&&current.rows.optJSONObject(pos).has("originalName")){
            try{BookAudit.hideEmbeddedTitle(opened,BookAudit.original(current,pos),current.name(pos));}
            catch(java.io.IOException e){opened.close();throw e;}
        }
        String fold=library.db.getString("fold:"+key,"");
        if(!fold.isEmpty()&&pos!=null){
            try{NoticeAudit.apply(opened,fold,current.name(pos));}
            catch(Exception e){opened.close();return super.openBook(key);}
        }
        return opened;
    }
    @Override public void onTrimMemory(int level){
        super.onTrimMemory(level);
        if(level>=TRIM_MEMORY_RUNNING_LOW)nearby.clear();
    }
    @Override void shelf(){nearby.clear();super.shelf();currentBook=null;localCatalog=null;}
    @Override String edition(){return "Full · 书源版";}
    TextView sourceStatus;
    void refreshSourceStatus(){
        if(sourceStatus==null)return;
        List<Library.SourceEntry> sources=library.sources();
        int enabled=0;
        for(Library.SourceEntry source:sources)if(source.enabled)enabled++;
        sourceStatus.setText(sources.isEmpty()?"＋ 添加书源或试读示例":
            enabled==0?"书源全部停用 · 点此管理":"已启用 "+enabled+" / "+sources.size()+" 个书源 · 管理");
    }
    @Override void sourceCenter(){manage();}
    @Override void shelfActions(LinearLayout header,LinearLayout body){
        importButton(body,12);localReadingButton(body);
    }
    @Override void localReadingButton(LinearLayout parent){
        TextView local=action("本地阅读",()->new LocalReading(this).show());
        round(local,accent,26);local.setTextColor(paper);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(dp(238),dp(54));
        size.gravity=Gravity.CENTER_HORIZONTAL;size.topMargin=dp(12);size.bottomMargin=dp(6);
        parent.addView(local,size);
    }
    @Override void extras(LinearLayout parent){
        sourceStatus=button("",this::manage);
        sourceStatus.setTextSize(15);
        refreshSourceStatus();
        parent.addView(sourceStatus,-1,-2);
        parent.addView(button("在线找书 · 原生与官网来源",this::search),-1,-2);
        LinearLayout row=box(true);
        weight(row,action("找书",this::search));
        weight(row,action("在线书架",this::books));
        weight(row,action("下载管理",this::downloadManager));

        parent.addView(row,-1,-2);
        List<String> ids=library.books();
        if(!ids.isEmpty()){
            String bid=ids.get(0),k=library.str("last:"+bid);
            if(!k.isEmpty()&&library.cached(k)){
                TextView t=action("继续 · "+library.str("title:"+bid)+"  "+prefs.getString(k+"name",""),()->open(k));
                t.setTextSize(14);t.setMaxLines(2);round(t,card,14);parent.addView(t,-1,-2);
            }
        }
    }
    void fail(Exception e){
        String message=Repository.explain(e);
        final String retryRepository=activeRepositoryUrl;
        final String retryFetch=activeRepositoryFetchUrl.isEmpty()?retryRepository:activeRepositoryFetchUrl;
        if(!activeRepositoryUrl.isEmpty()){
            repositoryStatus(activeRepositoryUrl,"失败",message);
            activeRepositoryUrl="";
            activeRepositoryFetchUrl="";
        }
        if(isDestroyed()||isFinishing())return;
        AlertDialog.Builder alert=new AlertDialog.Builder(this).setTitle("未能完成").setMessage(message);
        if(!retryRepository.isEmpty())alert.setPositiveButton("重试",(d,w)->updateRepository(retryRepository,retryFetch));
        else alert.setPositiveButton("知道了",null);
        if(!Repository.details(e).isEmpty())alert.setNeutralButton("诊断详情",(d,i)->
            new AlertDialog.Builder(this).setTitle("本次请求 · 查询参数已隐藏")
                .setMessage(Repository.details(e)).setPositiveButton("关闭",null).show());
        alert.show();
    }
    <T>void run(String title,Job<T> work,Done<T> done){
        run(title,work,done,this::fail);
    }
    <T>void run(String title,Job<T> work,Done<T> done,java.util.function.Consumer<Exception> failure){
        closePanel();
        LinearLayout l=box(false);l.setPadding(dp(24),dp(20),dp(24),dp(24));
        TextView status=label(title+"…",17,ink);runningStatus=status;l.addView(status);
        int n=++request;
        l.addView(action("取消",()->panel.cancel()));
        showSheet(l,-2);
        Dialog progress=panel;
        Source.CallGroup calls=new Source.CallGroup();activeCallGroups.add(calls);
        progress.setOnCancelListener(d->{request++;runningStatus=null;if(task!=null)task.cancel(true);calls.cancel();activeCallGroups.remove(calls);
            if(!activeRepositoryUrl.isEmpty()){repositoryStatus(activeRepositoryUrl,"已取消","");activeRepositoryUrl="";activeRepositoryFetchUrl="";}});
        task=worker.submit(()->{
            Source.enterCallGroup(calls);
            try{
                T result=work.run();
                runOnUiThread(()->{
                    if(request!=n||panel!=progress||!progress.isShowing())return;
                    runningStatus=null;closePanel();try{done.show(result);}catch(Exception e){failure.accept(e);}
                });
            }catch(Exception e){
                runOnUiThread(()->{if(request==n&&panel==progress&&progress.isShowing()){runningStatus=null;closePanel();failure.accept(e);}});
            }finally{
                Source.leaveCallGroup(calls);activeCallGroups.remove(calls);
            }
        });
    }
    LinearLayout sheet(String title){
        closePanel();
        LinearLayout l=box(false);l.setPadding(dp(16),dp(10),dp(16),dp(12));
        LinearLayout head=box(true);weight(head,label(title,19,ink));head.addView(action("关闭",this::closePanel));
        l.addView(head);return l;
    }
    void displaySheet(LinearLayout l){
        ScrollView wrap=new ScrollGrip.Pane(this);wrap.addView(l);showSheet(wrap,-2);
    }
    TextView button(String text,Runnable fn){
        TextView t=action(text,fn);round(t,card,12);return t;
    }
    EditText entry(String hint){
        EditText e=new EditText(this);e.setTextColor(ink);e.setHintTextColor(muted);e.setHint(hint);
        e.setSingleLine();e.setMinHeight(dp(50));return e;
    }
    private BatchDialog batch;
    void manage(){
        refreshSourceStatus();
        LinearLayout l=sheet("书源管理");
        l.addView(label("导入你信任的书源，或在在线找书中使用原生来源。仓库更新会先预览规则，确认后保存；实时可用性以请求结果为准。",14,ink));
        LinearLayout bar=box(true);l.addView(bar);
        weight(bar,action("本地 JSON",()->{
            closePanel();startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),71);
        }));
        weight(bar,action("粘贴 / 网址",this::paste));
        LinearLayout actions=box(true);l.addView(actions);
        weight(actions,action("书源仓库",this::repositories));
        weight(actions,action("导出规则 JSON",this::exportBackup));
        weight(actions,action("导出来源记录",this::exportSourceMetadata));
        LinearLayout checks=box(true);l.addView(checks);
        weight(checks,action("网络诊断",this::networkDiagnostics));
        weight(checks,action("批量检测书源",()->{batch=new BatchDialog(this);batch.show();}));
        List<Library.SourceEntry> all=new ArrayList<>(library.sources());
        all.sort((a,b)->Integer.compare(sourcePriority(b.id),sourcePriority(a.id)));
        String demoId=Library.sourceId(Source.DEMO,"栖读示例 · 离线");
        boolean hasDemo=false;for(Library.SourceEntry source:all)if(source.id.equals(demoId)){hasDemo=true;break;}
        if(!hasDemo)l.addView(button("试用离线示例《雨停以后》",()->parse(Demo.json)));
        l.addView(label("共 "+all.size()+" / "+Library.MAX_SOURCES+" 个 · 统计仅记录主动请求并保存在本地。支持 CSS、部分 XPath、JSONPath、动态搜索表单及常用 JS 转换。",13,muted));
        EditText filter=entry("搜索书源名称、分组或域名");l.addView(filter);
        ArrayList<Library.SourceEntry> visible=new ArrayList<>(all);
        Map<String,Library.SourceStats> statsBySource=library.sourceStats();
        BaseAdapter adapter=new BaseAdapter(){
            public int getCount(){return visible.size();}
            public Object getItem(int position){return visible.get(position);}
            public long getItemId(int position){return position;}
            public View getView(int position,View old,ViewGroup parent){
                LinearLayout item=old instanceof LinearLayout?(LinearLayout)old:box(false);
                if(item.getChildCount()==0){
                    LinearLayout top=box(true);item.addView(top);
                    Switch toggle=new Switch(FullMain.this);toggle.setTextColor(ink);toggle.setMinHeight(dp(48));weight(top,toggle);
                    top.addView(action("移除",()->{}));
                    top.addView(action("检测网络",()->{}));
                    item.addView(label("",12,muted));
                    item.addView(label("",12,muted));
                }
                Library.SourceEntry entry=visible.get(position);
                LinearLayout top=(LinearLayout)item.getChildAt(0);Switch toggle=(Switch)top.getChildAt(0);TextView remove=(TextView)top.getChildAt(1);
                toggle.setOnCheckedChangeListener(null);toggle.setText(entry.name);toggle.setChecked(entry.enabled);
                toggle.setOnCheckedChangeListener((v,enabled)->{library.setSourceEnabled(entry.id,enabled);refreshSourceStatus();});
                remove.setText("移除");remove.setOnClickListener(v->new AlertDialog.Builder(FullMain.this).setTitle("移除 "+entry.name+"？")
                    .setMessage("已缓存的章节仍可阅读。只移除这一份书源规则。").setNegativeButton("取消",null)
                    .setPositiveButton("移除",(d,i)->{library.removeSource(entry.id);manage();}).show());
                item.setTag(entry.id);
                JSONObject metadata=library.sourceRegistry==null?new JSONObject():library.sourceRegistry.entry(entry.id);
                ((TextView)item.getChildAt(1)).setText((entry.group.isEmpty()?"未分组":entry.group)+" · "+entry.host+" · "+metadata.optString("category","未分类")+" · 优先级 "+metadata.optInt("priority"));
                Library.SourceStats stats=statsBySource.get(entry.id);
                ((TextView)top.getChildAt(2)).setOnClickListener(v->checkSource(entry));
                String check=metadata.optString("status","untested");
                ((TextView)item.getChildAt(2)).setText((check.equals(SourceRegistry.VERIFIED)?"内置适配已有实测记录":check.equals(SourceRegistry.SEARCH_OK)?"搜索规则已通过":check.equals(SourceRegistry.FAILED)?"最近搜索检查失败": "规则尚未验证")+" · "+(stats==null?"暂无请求记录":stats.summary()));
                item.setOnLongClickListener(v->{configureSource(entry);return true;});
                return item;
            }
        };
        ListView sourceList=new ScrollGrip.Rows(this);sourceList.setDivider(null);sourceList.setAdapter(adapter);
        l.addView(sourceList,new LinearLayout.LayoutParams(-1,0,1));
        filter.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable s){
                String query=s.toString().trim().toLowerCase(Locale.ROOT);visible.clear();
                for(Library.SourceEntry entry:all)if(query.isEmpty()||entry.name.toLowerCase(Locale.ROOT).contains(query)
                    ||entry.host.contains(query)||entry.group.toLowerCase(Locale.ROOT).contains(query)
                    ||library.sourceRegistry!=null&&library.sourceRegistry.entry(entry.id).optString("category","").toLowerCase(Locale.ROOT).contains(query))visible.add(entry);
                adapter.notifyDataSetChanged();
            }
        });
        if(!all.isEmpty())l.addView(button("去找书",this::search));
        l.addView(label("只导入你信任且有权使用的书源。动态搜索可能先访问书源首页。仅转换受支持的 JS，不运行任意脚本。",13,muted));
        l.addView(action("法律免责声明",this::showDisclaimer));
        showSheet(l,-1);
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        if(code==73){
            if(result!=RESULT_OK||data==null||data.getData()==null||library.sourceRegistry==null)return;
            run("导出来源记录",()->{String json=library.sourceRegistry.exportJson();try(OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){if(out==null)throw new IOException("无法创建备份文件");out.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));}return true;},ok->toast("已导出来源记录；外部检测结果不会作为可信声明导入"));return;
        }
        if(code==72){
            if(result!=RESULT_OK||data==null||data.getData()==null)return;
            run("导出书源",()->{
                String output=library.exportSources(SOURCE_FILE_LIMIT);
                try(OutputStream stream=getContentResolver().openOutputStream(data.getData(),"wt")){
                    if(stream==null)throw new IOException("无法创建备份文件");
                    stream.write(output.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                return new JSONArray(output).length();
            },count->toast("已导出 "+count+" 个书源 JSON"));
            return;
        }
        if(code!=71){super.onActivityResult(code,result,data);return;}
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        if(!"content".equals(data.getData().getScheme())){toast("请选择系统文档");return;}
        run("检查书源",()->{
            InputStream raw=getContentResolver().openInputStream(data.getData());
            if(raw==null)throw new IOException("无法打开书源文件");
            try(BufferedInputStream input=new BufferedInputStream(raw)){
                if(RuleStream.startsWithArray(input))return review(RuleStream.read(input),"");
                String json=Source.read(input,SOURCE_FILE_LIMIT);
                return (Runnable)()->parse(json);
            }
        },Runnable::run);
    }
    void exportBackup(){
        Intent save=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json").putExtra(Intent.EXTRA_TITLE,"qidu-sources.json");
        startActivityForResult(save,72);
    }
    int sourcePriority(String id){return library.sourceRegistry==null?0:library.sourceRegistry.entry(id).optInt("priority",0);}
    void configureSource(Library.SourceEntry source){
        if(library.sourceRegistry==null){toast("来源记录文件不可用");return;}
        JSONObject metadata=library.sourceRegistry.entry(source.id);LinearLayout panel=sheet("设置书源 · "+source.name);
        EditText priority=entry("优先级（-100 到 100）");priority.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        priority.setText(Integer.toString(metadata.optInt("priority")));panel.addView(priority);
        String[] categories={"未分类","玄幻奇幻","仙侠修真","都市小说","历史军事","科幻末世","游戏电竞","悬疑灵异","现代言情","古代言情","轻小说","同人小说","短篇网文","男频","女频","综合小说"};
        Spinner category=new Spinner(this);ArrayAdapter<String> choices=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,categories);choices.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);category.setAdapter(choices);
        int selected=Arrays.asList(categories).indexOf(metadata.optString("category","未分类"));category.setSelection(Math.max(0,selected));panel.addView(category);
        panel.addView(button("保存分类和优先级",()->{try{int rank=Integer.parseInt(priority.getText().toString().trim());library.sourceRegistry.customize(source.id,rank,categories[category.getSelectedItemPosition()]);toast("书源设置已保存");manage();}catch(Exception e){fail(e);}}));displaySheet(panel);
    }
    void checkSource(Library.SourceEntry source){
        String example="三体";boolean nativeIndex=false;
        try{JSONObject raw=new JSONObject(library.sourceRaw(source.id));nativeIndex=CuratedWebsiteAdapter.KIND.equals(raw.optString("_builtinAdapter"));if(nativeIndex)example=raw.getJSONArray("curatedBooks").getJSONObject(0).getString("name");}catch(Exception ignored){}
        final boolean local=nativeIndex;
        LinearLayout panel=sheet("单条书源搜索检查");panel.addView(label(local?"本项检查本地精选书目检索，不代表官网网络、目录或正文当前可用。":"本次只检查搜索规则和搜索页响应，不代表目录或正文已验证。",13,muted));
        EditText keyword=entry("测试书名或关键词");keyword.setText(example);panel.addView(keyword);
        panel.addView(button("开始检查",()->{String query=keyword.getText().toString().trim();if(query.isEmpty()||query.length()>80){toast("关键词需为 1 至 80 个字");return;}
            run("检查 "+source.name,()->{try{List<WebsiteAdapter.BookInfo> hits=library.adapter(source.id).search(query);if(library.sourceRegistry!=null)library.sourceRegistry.checked(source.id,hits.isEmpty()?SourceRegistry.UNTESTED:SourceRegistry.SEARCH_OK,hits.isEmpty()?"此关键词无结果，不能据此判定失效":"搜索返回 "+hits.size()+" 条",System.currentTimeMillis());return hits.isEmpty()?"此关键词没有结果，请尝试其他书名或分类。":(local?"本地精选检索完成：":"搜索规则可用：")+"返回 "+hits.size()+" 条";}
                catch(Exception ex){if(library.sourceRegistry!=null)try{library.sourceRegistry.checked(source.id,SourceRegistry.FAILED,ex.getMessage(),System.currentTimeMillis());}catch(IOException ignored){}throw ex;}},result->{new AlertDialog.Builder(this).setTitle("搜索阶段检查结果").setMessage(result+"\n目录和正文仍未检查。").setPositiveButton("关闭",(d,w)->manage()).show();});
        }));displaySheet(panel);
    }
    void exportSourceMetadata(){
        if(library.sourceRegistry==null){toast("来源记录文件不可用");return;}
        Intent save=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE,"qidu-source-metadata.json");startActivityForResult(save,73);
    }
    Repository repository(){return new Repository(okhttp3.Dns.SYSTEM,getSystemService(android.net.ConnectivityManager.class));}
    void networkDiagnostics(){
        LinearLayout l=sheet("网络诊断");
        l.addView(label("分别检测 Wi-Fi、DNS、IPv4/IPv6、TCP、TLS 和 HTTP。查询参数会隐藏，路径仍可能含私密信息，分享前请检查。仅连接经过公网校验的地址，保留证书验证。",13,muted));
        EditText address=entry("HTTPS 页面或 JSON 仓库地址");
        address.setText("https://cdn.jsdelivr.net/gh/tickmao/Novel@master/sources/legado/full.json");
        l.addView(address);
        NetworkDiagnostics.Mode[] modes=NetworkDiagnostics.Mode.values();
        for(int i=0;i<modes.length;i+=2){
            LinearLayout row=box(true);l.addView(row);
            for(int j=i;j<Math.min(i+2,modes.length);j++){
                NetworkDiagnostics.Mode mode=modes[j];
                weight(row,button(mode.label,()->diagnose(address.getText().toString().trim(),mode)));
            }
        }
        l.addView(label("IPv4/IPv6 测试分别检查合规地址。TLS 1.2 / 1.3 可单独对比，不会自动修改业务设置；设备未启用的版本会报告原因。HTTPS 测试检查完整传输，书源仓库测试另查 JSON 规则。",13,muted));
        displaySheet(l);
    }
    void diagnose(String raw){
        diagnose(raw,NetworkDiagnostics.Mode.FULL);
    }
    void diagnose(String raw,NetworkDiagnostics.Mode mode){
            run(mode.label,()->WifiDiagnostics.describe(getSystemService(android.net.ConnectivityManager.class))+NetworkDiagnostics.run(raw,mode,getSystemService(android.net.ConnectivityManager.class)),report->{
                LinearLayout result=sheet(mode.label+"结果");
                int state=NetworkDiagnostics.status(report);
                TextView status=label(state==2?"● 失败 · 请查看对应阶段":state==1?"● 警告 · 部分项目待确认":"● 正常 · 本次测试完成",15,
                    state==2?0xffb04030:state==1?0xff966b20:accent);
                result.addView(status);
                TextView detail=label(report,14,ink);detail.setTextIsSelectable(true);detail.setGravity(Gravity.TOP);
                detail.setPadding(dp(8),dp(8),dp(8),dp(8));
                ScrollView scroll=new ScrollGrip.Pane(this);scroll.addView(detail);result.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
                result.addView(button("重新检测",()->diagnose(raw,mode)));
                result.addView(action("复制诊断报告",()->{
                    android.content.ClipboardManager clipboard=getSystemService(android.content.ClipboardManager.class);
                    if(clipboard!=null){clipboard.setPrimaryClip(ClipData.newPlainText("栖读网络诊断",report));toast("已复制，分享前请检查路径信息");}
                }));
                result.addView(action("公共 DNS 对照（仅诊断）",()->new AlertDialog.Builder(this)
                    .setTitle("向 Google 公共 DNS 查询此域名？")
                    .setMessage("仅发送目标域名，不发送路径或参数。对照结果不会替换系统 DNS，也不会用于访问书源。")
                    .setNegativeButton("取消",null).setPositiveButton("查询",(d,i)->run("公共 DNS 对照",()->PublicDnsDiagnostics.run(Repository.address(raw).host()),comparison->{
                        new AlertDialog.Builder(this).setTitle("公共 DNS 对照结果").setMessage(report+"\n"+comparison)
                            .setPositiveButton("关闭",null).setNeutralButton("复制报告",(a,b)->{
                                android.content.ClipboardManager clipboard=getSystemService(android.content.ClipboardManager.class);
                                if(clipboard!=null)clipboard.setPrimaryClip(ClipData.newPlainText("栖读 DNS 对照",report+"\n"+comparison));
                            }).show();
                    })).show()));
                result.addView(action("关闭",this::closePanel));showSheet(result,-1);
            });
    }
    void repositories(){
        LinearLayout l=sheet("书源仓库");
        l.addView(label("可保存多个主用或备用 HTTPS JSON 地址。每个地址独立下载并完整校验 JSON，确认后才导入，不自动切换到未知镜像。",14,ink));
        EditText address=entry("仓库 JSON 的 HTTPS 地址");l.addView(address);
        l.addView(button("添加仓库",()->{
            try{
                String url=Repository.address(address.getText().toString().trim()).toString();
                Set<String> repos=new LinkedHashSet<>(library.db.getStringSet("sourceRepos",Collections.emptySet()));
                if(repos.contains(url)){toast("这个仓库已添加");return;}
                if(repos.size()>=20)throw new Source.Invalid("最多保存 20 个仓库地址");
                repos.add(url);library.db.edit().putStringSet("sourceRepos",repos).apply();repositories();
            }catch(Exception e){fail(e);}
        }));
        l.addView(button("添加 tickmao/Novel 官方 GitHub Raw 备用地址",()->{
            TreeSet<String> repos=new TreeSet<>(library.db.getStringSet("sourceRepos",Collections.emptySet()));
            if(repos.contains(TICKMAO_GITHUB_RAW)){toast("备用地址已添加");return;}
            if(repos.size()>=20){toast("最多保存 20 个仓库地址");return;}
            repos.add(TICKMAO_GITHUB_RAW);library.db.edit().putStringSet("sourceRepos",repos).apply();repositories();
        }));
        TreeSet<String> repos=new TreeSet<>(library.db.getStringSet("sourceRepos",Collections.emptySet()));
        if(repos.isEmpty())l.addView(label("还没有仓库。你也可以直接导入单个书源文件。",13,muted));
        for(String url:repos){
            LinearLayout item=box(false);l.addView(item);LinearLayout row=box(true);item.addView(row);
            String repositoryName=url.equals(TICKMAO_GITHUB_RAW)?"GitHub Raw · tickmao/Novel":HttpUrl.get(url).host();
            weight(row,label(repositoryName,14,ink));
            item.addView(label(HttpUrl.get(url).encodedPath(),12,muted));
            String api=GitHubRepository.api(url);
            if(api!=null)item.addView(action("从 GitHub 官方 API 读取",()->new AlertDialog.Builder(this).setTitle("改用同一仓库的官方 API？")
                .setMessage("将从 api.github.com 读取同一仓库、版本和文件：\n"+api+"\n保留原地址，不自动切换。仍会校验完整 JSON，并在确认后才导入。GitHub 有匿名访问频率和文件大小限制。")
                .setNegativeButton("取消",null).setPositiveButton("读取",(d,w)->updateRepository(url,api)).show()));
            String state=repositoryStatus(url);
            item.addView(label(state.isEmpty()?"未检测":state,12,state.startsWith("失败")||state.startsWith("failed")?0xffb04030:muted));
            row.addView(action("更新",()->new AlertDialog.Builder(this).setTitle("读取书源仓库？")
                .setMessage("将从 "+HttpUrl.get(url).host()+" 下载 JSON。下载内容不会自动执行脚本，也不会自动保存。")
                .setNegativeButton("取消",null).setPositiveButton("继续",(d,w)->updateRepository(url)).show()));
            row.addView(action("移除",()->{
                Set<String> next=new LinkedHashSet<>(library.db.getStringSet("sourceRepos",Collections.emptySet()));next.remove(url);
                library.db.edit().putStringSet("sourceRepos",next).apply();repositories();
            }));
        }
        if(!repos.isEmpty())l.addView(button("检查全部仓库（不导入）",()->updateAllRepositories(new ArrayList<>(repos))));
        displaySheet(l);
    }
    void updateAllRepositories(List<String> urls){
        if(urls.isEmpty())return;
        final int[] done={0},success={0},failed={0};
        run("检查全部书源仓库",()->{
            for(String url:urls){
                NetworkTransport.checkCancelled();
                repositoryStatus(url,"检测中","");
                try{RuleStream.Result result=repository().load(url);success[0]++;repositoryStatus(url,"检查可读取，尚未导入",result.total+" 条，兼容 "+result.good.size()+" 条");}
                catch(Exception e){NetworkTransport.checkCancelled();failed[0]++;repositoryStatus(url,"失败",Repository.explain(e));}
                done[0]++;
            }
            return true;
        },ignored->{new AlertDialog.Builder(this).setTitle("仓库检查完成").setMessage("已处理 "+done[0]+" 个仓库\n可读取："+success[0]+"\n失败："+failed[0]+"\n本次没有导入书源。请点对应仓库的更新按钮，预览并确认导入。原有书源保持不变。").setPositiveButton("关闭",(d,w)->repositories()).show();});
    }
    void updateRepository(String url){updateRepository(url,url);}
    void updateRepository(String url,String fetchUrl){
        activeRepositoryUrl=url;activeRepositoryFetchUrl=fetchUrl;repositoryStatus(url,"更新中","");
        run("读取书源仓库",()->{
            final int taskId=request;final TextView status=runningStatus;
            return review(repository().load(fetchUrl,(bytes,total,elapsed)->{
                String size=String.format(Locale.ROOT,"%.2f",bytes/1048576.0);
                String expected=total>=0?" / "+String.format(Locale.ROOT,"%.2f",total/1048576.0)+" MiB":" MiB";
                String message="读取书源仓库…\n已接收 "+size+expected+" · "+String.format(Locale.ROOT,"%.0f",elapsed>0?bytes/1024.0*1000/elapsed:0)+" KiB/s\n最多 10 分钟，可取消；完整校验后才显示导入预览";
                runOnUiThread(()->{if(request==taskId&&runningStatus==status&&status!=null)status.setText(message);});
            }),url);
        },result->{
            repositoryStatus(url,"已读取，等待确认",fetchUrl.equals(url)?"":"通过 GitHub 官方 API 读取");activeRepositoryUrl="";activeRepositoryFetchUrl="";result.run();
        });
    }
    String repositoryStatus(String url){
        try{
            JSONObject item=new JSONObject(library.db.getString("sourceRepoStatus","{}")).optJSONObject(url);
            if(item==null)return "";
            String status=item.optString("status","");
            String detail=item.optString("detail","");
            if(detail.length()>96)detail=detail.substring(0,96)+"…";
            String savedNetwork=item.optString("network","请求网络未记录，请重新检测");
            long time=item.optLong("time",0);
            String when=time>0?new java.text.SimpleDateFormat("MM-dd HH:mm:ss",Locale.CHINA).format(new Date(time)):"时间未记录";
            return status+" · 上次检测 "+when+"\n"+savedNetwork+(detail.isEmpty()?"":"\n"+detail);
        }catch(Exception e){return "";}
    }
    void repositoryStatus(String url,String status,String detail){
        try{
            JSONObject all=new JSONObject(library.db.getString("sourceRepoStatus","{}"));
            JSONObject previous=all.optJSONObject(url);
            String network;
            if(previous!=null&&!status.equals("更新中")&&!status.equals("检测中")&&previous.has("network"))network=previous.optString("network");
            else try{network=NetworkRoute.capture(getSystemService(android.net.ConnectivityManager.class)).describe().split("\n")[0];}
            catch(Exception unavailable){network="请求网络：不可用";}
            JSONObject item=new JSONObject().put("status",status).put("detail",detail==null?"":detail).put("time",System.currentTimeMillis());
            item.put("network",network);
            all.put(url,item);library.db.edit().putString("sourceRepoStatus",all.toString()).apply();
        }catch(Exception ignored){}
    }
    void paste(){
        LinearLayout l=sheet("导入书源");EditText input=entry("粘贴 JSON 或 HTTPS 地址");
        input.setSingleLine(false);input.setMaxLines(5);l.addView(input);
        l.addView(button("检查来源",()->{
            String s=input.getText().toString().trim();
            if(s.startsWith("{")||s.startsWith("[")){parse(s);return;}
            try{
                HttpUrl u=Repository.address(s);
                new AlertDialog.Builder(this).setTitle("从 "+u.host()+" 获取规则？")
                    .setMessage("仅下载这一次，不自动订阅。").setNegativeButton("取消",null)
                    .setPositiveButton("继续",(d,i)->run("下载规则",()->review(repository().load(s),s),Runnable::run)).show();
            }catch(Exception e){fail(e);}
        }));displaySheet(l);
    }
    void parse(String json){
        try{
            JSONObject metadata=new JSONObject(json);
            if(metadata.optInt("version")==1&&metadata.opt("entries") instanceof JSONObject){
                new AlertDialog.Builder(this).setTitle("导入来源分类和版本记录？").setMessage("记录中的来源检测结果会重置为未验证。书源规则、阅读进度和缓存不会变化。")
                    .setNegativeButton("取消",null).setPositiveButton("导入",(d,i)->run("导入来源记录",()->{if(library.sourceRegistry==null)throw new IOException("来源记录文件不可用");library.sourceRegistry.importJson(json);return true;},ok->{toast("来源记录已导入");manage();})).show();return;
            }
        }catch(JSONException ignored){}
        run("校验规则",()->{
            if(json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>SOURCE_FILE_LIMIT)throw new Source.Invalid("书源文件超过 16 MiB 限制");
            int depth=0;boolean quoted=false;
            for(int i=0;i<json.length();i++){
                char ch=json.charAt(i);
                if(ch=='\\'&&quoted){i++;continue;}
                if(ch=='"')quoted=!quoted;
                if(!quoted&&(ch=='{'||ch=='[')&&++depth>20)throw new Source.Invalid("JSON 嵌套过深");
                if(!quoted&&(ch=='}'||ch==']')&&--depth<0)throw new Source.Invalid("JSON 格式错误");
                if(!quoted&&ch=='\'')throw new Source.Invalid("请使用标准 JSON 格式");
            }
            if(depth!=0||quoted)throw new Source.Invalid("JSON 不完整");
            JSONArray a=json.trim().startsWith("[")?new JSONArray(json):new JSONArray().put(new JSONObject(json));
            if(a.length()==0||a.length()>Library.MAX_SOURCES)throw new Source.Invalid("一次最多导入 5000 个书源");
            Map<String,Source> good=new LinkedHashMap<>();String reason="";
            for(int i=0;i<a.length();i++){
                try{Source s=new Source(a.getJSONObject(i));good.put(s.id,s);}
                catch(Exception e){if(reason.isEmpty())reason=e instanceof Source.Invalid?e.getMessage():"缺少必需字段";}
            }
            if(good.isEmpty())throw new Source.Invalid(reason);
            return review(good,a.length(),reason);
        },Runnable::run);
    }
    Runnable review(RuleStream.Result result)throws Exception{
        return review(result.good,result.total,result.reason,"");
    }
    Runnable review(Map<String,Source> good,int scanned,String reason)throws Exception{
        return review(good,scanned,reason,"");
    }
    Runnable review(RuleStream.Result result,String origin)throws Exception{
        String transfer=result.transferredBytes>0?String.format(Locale.ROOT,"完整读取 %.2f MiB，用时 %.1f 秒；已校验全部 %d 条记录。\n",result.transferredBytes/1048576.0,result.transferMillis/1000.0,result.total):"";
        if(!result.skipped.isEmpty())transfer+="跳过分类：\n"+result.skipSummary()+"\n";
        return review(result.good,result.total,result.reason,origin,transfer);
    }
    Runnable review(Map<String,Source> good,int scanned,String reason,String origin)throws Exception{
        return review(good,scanned,reason,origin,"");
    }
    Runnable review(Map<String,Source> good,int scanned,String reason,String origin,String transfer)throws Exception{
            long total=library.sourceCount();
            StringBuilder msg=new StringBuilder("请确认书源可信且有权使用。导入规则不授予作品下载或传播权。\n"+transfer+"旧 HTTP 地址仅尝试同站 HTTPS。规则可解析不代表站点在线，建议导入后批量检测。启用后，搜索词和阅读请求会发送至所选网站。\n");
            for(Source s:good.values()){
                boolean exists=library.sourceEntry(s.id)!=null;
                if(!exists)total++;
                msg.append("\n").append(s.name).append(exists?"（更新）":"").append("\n").append(s.group.isEmpty()?"未分组":s.group)
                    .append(" · ").append(s.host).append("\n");
            }
            if(total>Library.MAX_SOURCES)throw new Source.Invalid("最多保存 "+Library.MAX_SOURCES+" 个书源");
            if(good.size()<scanned)msg.append("\n跳过重复、超限或不支持的规则 ").append(scanned-good.size()).append(" 条 ").append(reason);
            return (Runnable)()->{
                CheckBox enableNew=new CheckBox(this);enableNew.setText("启用新增书源（已有启停选择保持不变）");enableNew.setChecked(good.size()<=50);
                LinearLayout content=box(false);ScrollView preview=new ScrollGrip.Pane(this);TextView text=label(msg.toString(),14,ink);text.setTextIsSelectable(true);preview.addView(text);
                int height=msg.length()>1200?Math.min(dp(360),getResources().getDisplayMetrics().heightPixels/2):-2;
                content.addView(action("查看法律免责声明",this::showDisclaimer));
                content.addView(preview,new LinearLayout.LayoutParams(-1,height));content.addView(enableNew);
                new AlertDialog.Builder(this).setTitle("导入 "+good.size()+" 个书源？").setView(content)
                .setOnCancelListener(d->repositoryReviewStatus(origin,"已取消导入",0)).setNegativeButton("取消",(d,i)->repositoryReviewStatus(origin,"已取消导入",0)).setPositiveButton("导入",(d,i)->{
                    run("保存书源",()->{library.importSources(good.values(),enableNew.isChecked(),origin);return good.size();},count->{repositoryReviewStatus(origin,"已导入",count);toast("已保存 "+count+" 个书源");manage();});
                }).show();};
    }
    void repositoryReviewStatus(String origin,String status,int count){
        if(library.db.getStringSet("sourceRepos",Collections.emptySet()).contains(origin))repositoryStatus(origin,status,count>0?count+" 个兼容书源已保存":"原有书源保持不变");
    }
    String lastQuery="";
    void search(){
        LinearLayout l=sheet("在线找书");EditText keyword=entry("书名或作者；结果取决于来源收录和连通性");keyword.setText(lastQuery);l.addView(keyword);
        l.addView(label("原生在线来源与官网检索分别展示。起点、番茄目前在浏览器完成搜索和阅读，尚不支持本应用内下载。",14,muted));
          l.addView(button("书海阁 · 原生在线搜索",()->searchShuhaige(keyword.getText().toString())));
        Runnable searchEnabled=()->{
            lastQuery=keyword.getText().toString().trim();
            if(lastQuery.isEmpty()||lastQuery.length()>80){toast("请输入 1 至 80 个字");return;}
            ArrayList<String> ids=new ArrayList<>();
            for(Library.SourceEntry entry:library.sources())if(entry.enabled&&!entry.host.equals(Source.DEMO)&&!library.sourceRaw(entry.id).contains(CuratedWebsiteAdapter.KIND))ids.add(entry.id);
            if(ids.isEmpty()){toast("暂无已启用的全站在线书源；精选书目和演示源不参与全站搜索");return;}
            aggregate(ids,lastQuery);
        };
        keyword.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        keyword.setOnEditorActionListener((v,i,e)->{if(i==android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH){searchEnabled.run();return true;}return false;});
        l.addView(button("搜索已启用的原生在线书源",searchEnabled));
        l.addView(action("选择单个书源搜索",()->{lastQuery=keyword.getText().toString().trim();sourceSearch();}));
        l.addView(button("笔趣阁7 · 原生在线试用",()->{
            String query=keyword.getText().toString().trim();if(query.isEmpty()||query.length()>80){toast("请输入 1 至 80 个字");return;}lastQuery=query;
            run("搜索笔趣阁7（目录和正文在选书后加载）",()->{
                OnlineSources.Checked checked=OnlineSources.searchBiquge(query,null);
                if(checked.hits.length()==0)return checked;
                synchronized(library){
                    String existing=library.sourceRaw(checked.source.id);OnlineSources.checkExisting(checked.source,existing);
                    if(existing.isEmpty())library.saveSource(checked.source,true);else library.setSourceEnabled(checked.source.id,true);
                }
                if(library.sourceRegistry!=null)library.sourceRegistry.checked(checked.source.id,SourceRegistry.SEARCH_OK,"本机关键词搜索通过；目录和正文尚未检测",System.currentTimeMillis());
                library.db.edit().putString("preferredSource",checked.source.id).apply();return checked;
            },checked->{refreshSourceStatus();results(checked.source.id,checked.hits);},error->{
                LinearLayout failed=sheet("笔趣阁7 搜索失败");failed.addView(label(Repository.explain(error),15,ink));
                failed.addView(label("尚未获得此来源的有效搜索结果。可继续搜索其他已启用来源；原有书源、缓存和进度保留。",14,muted));
                failed.addView(button("搜索其他已启用来源",()->{
                    ArrayList<String> ids=new ArrayList<>();
                    for(Library.SourceEntry entry:library.sources())if(entry.enabled&&!entry.host.equals(Source.DEMO)&&!entry.host.equals("www.biquge7.xyz")&&!library.sourceRaw(entry.id).contains(CuratedWebsiteAdapter.KIND))ids.add(entry.id);
                    if(ids.isEmpty()){toast("没有其他已启用的全站在线来源");return;}aggregate(ids,query);
                }));
                failed.addView(action("诊断详情",()->new AlertDialog.Builder(this).setTitle("本次搜索诊断").setMessage(Repository.details(error)).setPositiveButton("关闭",null).show()));
                failed.addView(action("返回搜索",this::search));displaySheet(failed);
            });
        }));
        l.addView(label("此候选的公网连接尚未验证成功。试用仅请求搜索页；有结果才保存来源，目录和正文分别在选书和阅读时加载。",13,muted));
        l.addView(button("起点 · 官网搜索（浏览器）",()->officialSearch("qidian",keyword.getText().toString())));
        l.addView(button("番茄 · 官网搜索（浏览器）",()->officialSearch("fanqie",keyword.getText().toString())));
        l.addView(action("管理书源",this::manage));displaySheet(l);
    }
      void searchShuhaige(String keyword){
          String query=keyword.trim();if(query.isEmpty()||query.length()>80){toast("请输入 1 至 80 个字");return;}lastQuery=query;
          run("搜索书海阁",()->{
              OnlineSources.Checked checked=OnlineSources.searchShuhaige(query);
              if(checked.hits.length()==0)return checked;
              synchronized(library){
                  String existing=library.sourceRaw(checked.source.id);OnlineSources.checkExisting(checked.source,existing);
                  if(existing.isEmpty())library.saveSource(checked.source,true);else library.setSourceEnabled(checked.source.id,true);
              }
              if(library.sourceRegistry!=null)library.sourceRegistry.checked(checked.source.id,SourceRegistry.SEARCH_OK,"本机关键词搜索通过；目录和正文分别加载",System.currentTimeMillis());
              library.db.edit().putString("preferredSource",checked.source.id).apply();return checked;
          },checked->{refreshSourceStatus();results(checked.source.id,checked.hits);});
      }
      void officialSearch(String platform,String query){
        try{lastQuery=query.trim();startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(OnlineSources.official(platform,query).toString())).addCategory(Intent.CATEGORY_BROWSABLE));}
        catch(ActivityNotFoundException missing){toast("没有可用浏览器，请先安装浏览器");}
        catch(Exception error){fail(error);}
    }
    void sourceSearch(){
        ArrayList<Library.SourceEntry> enabled=new ArrayList<>();
        for(Library.SourceEntry entry:library.sources())if(entry.enabled&&!library.sourceRaw(entry.id).contains(CuratedWebsiteAdapter.KIND))enabled.add(entry);
        if(enabled.isEmpty()){toast("暂无已启用的原生在线来源，可先试用候选或打开官网搜索");return;}
        LinearLayout l=sheet("找书");
        EditText query=entry("书名或作者");l.addView(query);
        l.addView(label("选择单个来源，或同时搜索全部已启用来源。",13,muted));
        ArrayList<String> ids=new ArrayList<>(),labels=new ArrayList<>();
        for(Library.SourceEntry source:enabled){ids.add(source.id);labels.add(source.name+" · "+source.host);}
        labels.add("同时搜索全部已启用来源（"+enabled.size()+"）");
        Spinner choices=new Spinner(this);
        ArrayAdapter<String> sourceAdapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,labels);
        sourceAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);choices.setAdapter(sourceAdapter);
        String preferred=library.str("preferredSource");int preferredIndex=ids.indexOf(preferred);
        choices.setSelection(preferredIndex<0?0:preferredIndex);
        if(enabled.size()==1&&enabled.get(0).host.equals(Source.DEMO)&&lastQuery.isEmpty())query.setText("雨停");
        else query.setText(lastQuery);
        Runnable go=()->{
            String key=query.getText().toString().trim();
            if(key.isEmpty()||key.length()>80){toast("请输入 1 至 80 个字");return;}
            int selected=choices.getSelectedItemPosition();
            lastQuery=key;
            if(selected==ids.size()){
                new AlertDialog.Builder(this).setTitle("同时搜索全部已启用来源？")
                    .setMessage("本次关键词会发送给 "+ids.size()+" 个书源网站。搜索最多并发 3 个请求，可随时取消。")
                    .setNegativeButton("取消",null).setPositiveButton("搜索",(d,i)->aggregate(ids,key)).show();
                return;
            }
            String sourceId=ids.get(selected);Library.SourceEntry source=enabled.get(selected);
            library.db.edit().putString("preferredSource",sourceId).apply();
            run("搜索 "+source.name,()->searchRows(library.adapter(sourceId).search(key)),
                hits->results(sourceId,hits));
        };
        query.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        query.setOnEditorActionListener((v,i,e)->{if(i==3){go.run();return true;}return false;});
        l.addView(choices);l.addView(button("搜索",go));l.addView(action("管理书源",this::manage));displaySheet(l);
    }
    void aggregate(List<String> sourceIds,String key){
        if(sourceIds.size()>50){toast("单次多源搜索最多 50 个来源。请先停用部分书源，或逐个搜索");return;}
        run("搜索 "+sourceIds.size()+" 个书源（本轮最多 25 秒）",()->{
            final int taskId=request;final TextView status=runningStatus;
            return SearchBatch.run(sourceIds,25000,id->searchRows(library.adapter(id).search(key)),(done,total,hits)->{
                String progress="已完成 "+done+" / "+total+" 个来源，找到 "+hits+" 条结果\n本轮最多 25 秒，超时来源可单独重试";
                runOnUiThread(()->{if(request==taskId&&runningStatus==status&&status!=null)status.setText(progress);});
            });
        },report->grouped(report.hits,report.failures));
    }
    void results(String sourceId,JSONArray hits){grouped(Collections.singletonMap(sourceId,hits));}
    JSONArray searchRows(List<WebsiteAdapter.BookInfo> hits)throws Exception{
        JSONArray rows=new JSONArray();for(WebsiteAdapter.BookInfo b:hits)rows.put(new JSONObject().put("sourceId",b.sourceId).put("name",b.name)
            .put("author",b.author).put("cover",b.cover).put("intro",b.intro).put("url",b.url));return rows;
    }
    void grouped(Map<String,JSONArray> found){grouped(found,Collections.emptyMap());}
    void grouped(Map<String,JSONArray> found,Map<String,Exception> failures){
        Map<String,List<JSONObject>> groups=new LinkedHashMap<>();
        ArrayList<String> empty=new ArrayList<>();
        for(Map.Entry<String,JSONArray> e:found.entrySet()){
            JSONArray hits=e.getValue();if(hits.length()==0){
                Library.SourceEntry source=library.sourceEntry(e.getKey());empty.add(source==null?e.getKey():source.name);
            }
            for(int i=0;i<hits.length();i++){
                JSONObject hit=hits.optJSONObject(i);
                String key=hit.optString("name").trim().replaceAll("\\s+"," ").toLowerCase(Locale.ROOT)
                    +"\n"+hit.optString("author").trim().replaceAll("\\s+"," ").toLowerCase(Locale.ROOT);
                groups.computeIfAbsent(key,k->new ArrayList<>()).add(hit);
            }
        }
        LinearLayout l=sheet(found.isEmpty()&&!failures.isEmpty()?"搜索请求全部失败":"找到 "+groups.size()+" 本");
        if(!empty.isEmpty())l.addView(label("搜索完成，未找到匹配书籍 · "+String.join("、",empty),13,muted));
        if(!failures.isEmpty())l.addView(label("请求失败 "+failures.size()+" 个来源（不计为无匹配书籍）",14,ink));
        for(List<JSONObject> group:groups.values()){
            JSONObject hit=group.get(0);String title=hit.optString("name");
            TextView row=action(title+"   "+hit.optString("author"),()->{
                if(group.size()==1){details(hit);return;}
                LinearLayout choices=sheet(title);
                for(JSONObject option:group)choices.addView(action(domain(option),()->details(option)));
                choices.addView(button("返回结果",()->grouped(found,failures)));displaySheet(choices);
            });
            row.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);l.addView(row);
            l.addView(label(group.size()>1?group.size()+" 个来源 · 点按选择":domain(hit),13,muted));
        }
        for(Map.Entry<String,Exception> failure:failures.entrySet()){
            Library.SourceEntry source=library.sourceEntry(failure.getKey());String name=source==null?failure.getKey():source.name;
            l.addView(label(name+"："+Repository.explain(failure.getValue()),13,muted));
            l.addView(action("单独重试 · "+name,()->run("搜索 "+name,()->searchRows(library.adapter(failure.getKey()).search(lastQuery)),hits->results(failure.getKey(),hits))));
            l.addView(action("诊断详情 · "+name,()->new AlertDialog.Builder(this).setTitle(name).setMessage(Repository.details(failure.getValue())).setPositiveButton("关闭",null).show()));
        }
        l.addView(button("重新搜索",this::search));displaySheet(l);
    }
    String domain(JSONObject hit){return HttpUrl.get(hit.optString("url")).host();}
    void details(JSONObject hit){
        String title=hit.optString("name"),url=hit.optString("url"),sourceId=hit.optString("sourceId");
        run("读取目录",()->{
            Library.Catalog cached=library.findCatalog(url,sourceId);
            if(cached!=null)return cached;
            WebsiteAdapter adapter=library.adapter(sourceId.isEmpty()?domain(hit):sourceId);
            cached=library.findCatalog(url,adapter.info().id);
            if(cached!=null)return cached;
            JSONArray chapters=new JSONArray();for(WebsiteAdapter.Chapter chapter:adapter.catalog(url))chapters.put(new JSONObject().put("name",chapter.title).put("url",chapter.url));
            return new Catalog(title,url,chapters,adapter.info().id).metadata(hit.optString("cover"),hit.optString("author")).extendedMetadata(hit.optString("intro"),"");
        },this::catalog);
    }
    void books(){
        LinearLayout l=sheet("在线书架");
        List<String> books=library.books();
        l.addView(label(books.isEmpty()?"从搜索结果打开章节后自动加入书架":"点书名接着读，长按可移除本书及缓存",14,muted));
        for(String bid:books){
            String name=library.str("title:"+bid),k=library.str("last:"+bid);
            LinearLayout row=box(true);l.addView(row);
            TextView t=action(name,()->{if(k.isEmpty())loadCatalog(bid);else open(k);});
            t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);weight(row,t);
            t.setOnLongClickListener(v->{
                new AlertDialog.Builder(this).setTitle("移除《"+name+"》？")
                    .setMessage("此书的缓存和阅读进度会一并删除。").setNegativeButton("取消",null)
                    .setPositiveButton("移除",(d,i)->run("移除缓存",()->{library.remove(bid,prefs);if(personal!=null)personal.remove(bid);return true;},b->{shelf();books();})).show();
                return true;
            });
            row.addView(action("目录",()->loadCatalog(bid)));
            l.addView(label(library.str("host:"+bid)+"  "+prefs.getString(k+"name",""),13,muted));
        }
        l.addView(button("去找书",this::search));displaySheet(l);
    }
    void loadCatalog(String bid){run("读取目录",()->library.load(bid),this::catalog);}
    void refresh(Catalog c){new CatalogReview(this,c,-1,0,0).fetch(false);}
    void inspectAgain(Catalog c){new CatalogReview(this,c,0,0,0).fetch(true);}
    void catalog(Catalog c){
        LinearLayout l=sheet(c.title);l.setGravity(Gravity.TOP);
        boolean curated=c.host.equals("www.17k.com")&&library.sourceRaw(c.sourceId).contains(CuratedWebsiteAdapter.KIND);
        if(curated)l.addView(label("仅列公开免费章节；收费或需要登录的章节不会下载。",13,muted));
        String last=library.str("last:"+c.id);
        LinearLayout info=box(true);l.addView(info);
        weight(info,label(c.host+" · "+c.ids.size()+" 章",13,muted));
        info.addView(action("选章下载",()->selectDownloadChapters(c)));
        info.addView(action("更新目录",()->refresh(c)));
        LinearLayout tools=box(true);l.addView(tools);
        weight(tools,action("作品信息",()->bookInformation(c)));
        weight(tools,button("换源与补章",()->repairOptions(c)));
        LinearLayout quick=box(true);l.addView(quick);
        weight(quick,button(curated?"一键下载免费章节":"一键下载全部章节",()->batch(c,0,0,0)));
        quick.addView(action("更多下载",()->modes(c)));
        ListView view=new ScrollGrip.Rows(this);view.setDivider(null);
        EditText filter=entry("搜索章节名或输入章序");l.addView(filter);
        TextView empty=label("没有匹配的章节",15,muted);l.addView(empty);view.setEmptyView(empty);
        ArrayList<Integer> matches=new ArrayList<>();
        BaseAdapter adapter=new BaseAdapter(){
            public int getCount(){return matches.size();}
            public Object getItem(int i){return c.name(matches.get(i));}
            public long getItemId(int i){return matches.get(i);}
            public View getView(int i,View old,ViewGroup parent){
                i=matches.get(i);String k=c.ids.get(i);
                boolean saved=library.cached(k);
                String actual=saved?library.cachedHost(k):"";
                String origin=c.rows.optJSONObject(i).optString("originHost");
                String alternate=!origin.isEmpty()?" · 补章 "+origin:"";
                if(!actual.isEmpty()&&!actual.equals(c.host)&&!actual.equals(origin))alternate=" · 换源 "+actual;
                TextView row=label((last.equals(k)?"在读  ":"")+c.name(i)+alternate+(saved?"   · 已缓存":""),16,last.equals(k)?accent:ink);
                row.setMinHeight(dp(52));return row;
            }
        };
        view.setAdapter(adapter);
        view.setOnItemClickListener((p,v,i,k)->read(c,matches.get(i)));
        Runnable fill=()->{
            String q=filter.getText().toString().trim().toLowerCase(Locale.ROOT);
            matches.clear();
            for(int i=0;i<c.ids.size();i++)if(ReaderNavigation.matches(c.name(i),i+1,q))matches.add(i);
            adapter.notifyDataSetChanged();
            view.setSelection(q.isEmpty()?Math.max(0,c.ids.indexOf(last)-2):0);
        };
        filter.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int n){}
            public void onTextChanged(CharSequence s,int a,int b,int n){fill.run();}
            public void afterTextChanged(Editable s){}
        });
        fill.run();
        l.addView(view,new LinearLayout.LayoutParams(-1,0,1));showSheet(l,-1);
    }
    void repairOptions(Catalog c){
        LinearLayout l=sheet("换源与补章");
        Switch automatic=new Switch(this);automatic.setText("自动换源 · 所有在线书籍");
        automatic.setChecked(library.db.getBoolean("autoSwitch",false));
        automatic.setOnCheckedChangeListener((v,on)->library.db.edit().putBoolean("autoSwitch",on).apply());
        l.addView(automatic);
        l.addView(label("原书源停用、请求失败或正文校验失败时，向最多 15 条已启用的备用书源发送书名，核对作品和章节后再保存。已有缓存优先，本地阅读不会联网。",14,muted));
        l.addView(button("全书核对",()->new AuditPanel(this,c).scan()));
        l.addView(button("检测并补齐目录缺章",()->new CatalogReview(this,c,-1,0,0).repairStored()));
        l.addView(label("补齐本地正文 · 按目录位置，从 1 开始。仅下载所选范围内未缓存的章节。",14,muted));
        EditText first=entry("起始位置"),last=entry("结束位置");
        for(EditText field:new EditText[]{first,last}){field.setInputType(InputType.TYPE_CLASS_NUMBER);l.addView(field);}
        int next=Math.max(0,c.ids.indexOf(library.str("last:"+c.id)));
        int begin=next;
        while(next<c.ids.size()&&library.cached(c.ids.get(next)))next++;
        if(next==c.ids.size()){
            next=0;
            while(next<begin&&library.cached(c.ids.get(next)))next++;
            if(next==begin)next=c.ids.size();
        }
        if(next<c.ids.size()){
            first.setText(String.valueOf(next+1));last.setText(String.valueOf(next+1));
            l.addView(label("下一处未缓存 · "+c.name(next),14,ink));
        }
        l.addView(button("补齐所选正文",()->{
            try{
                int a=Integer.parseInt(first.getText().toString()),b=Integer.parseInt(last.getText().toString());
                if(a<1||b<a||b>c.ids.size()){toast("请输入 1 至 "+c.ids.size()+" 的有效范围");return;}
                List<Integer> rows=new ArrayList<>();
                for(int i=a-1;i<b;i++)rows.add(i);
                enqueueDownloads(c,rows);
            }catch(NumberFormatException e){toast("请输入有效目录位置");}
        }));
        l.addView(button("返回目录",()->catalog(c)));displaySheet(l);
    }
    void bookInformation(Catalog c){
        LinearLayout l=sheet(c.title);
        l.addView(label("作者："+(c.author.isEmpty()?"暂无信息":c.author),16,ink));
        l.addView(label(c.host,13,muted));
        if(!c.latestChapter.isEmpty())l.addView(label("最新章节："+c.latestChapter,14,ink));
        TextView intro=label(c.intro.isEmpty()?"尚未获取简介，可刷新作品信息。":c.intro,16,ink);
        intro.setTextIsSelectable(true);l.addView(intro);
        l.addView(button("刷新作品信息",()->run("读取作品信息",()->{
            WebsiteAdapter adapter=library.adapter(library.sourceForCatalog(c).id);
            WebsiteAdapter.BookInfo details=adapter.details(c.url);
            c.metadata(details.cover.isEmpty()?c.cover:details.cover,details.author.isEmpty()?c.author:details.author)
                .extendedMetadata(details.intro,details.latestChapter);
            if(!library.str("title:"+c.id).isEmpty())library.store(c);
            return c;
        },this::bookInformation)));
        l.addView(button("返回目录",()->catalog(c)));displaySheet(l);
    }
    void selectDownloadChapters(Catalog c){
        closePanel();
        LinearLayout l=sheet("选择章节下载");
        l.addView(label("手动勾选后可在下载管理中开始。已缓存章节自动跳过。",13,muted));
        boolean[] checked=new boolean[c.ids.size()];
        ListView list=new ScrollGrip.Rows(this);list.setDivider(null);
        BaseAdapter adapter=new BaseAdapter(){
            public int getCount(){return c.ids.size();}
            public Object getItem(int position){return c.name(position);}
            public long getItemId(int position){return position;}
            public View getView(int position,View old,ViewGroup parent){
                CheckBox item=old instanceof CheckBox?(CheckBox)old:new CheckBox(FullMain.this);
                boolean cached=library.cached(c.ids.get(position));
                item.setOnCheckedChangeListener(null);item.setText(c.name(position)+(cached?" · 已缓存":""));
                item.setChecked(!cached&&checked[position]);item.setEnabled(!cached);
                item.setOnCheckedChangeListener((button,value)->checked[position]=value);
                return item;
            }
        };
        list.setAdapter(adapter);l.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        l.addView(action("选择前 50 个未缓存章节",()->{
            int count=0;
            for(int i=0;i<checked.length;i++){
                checked[i]=!library.cached(c.ids.get(i))&&count<50;
                if(checked[i])count++;
            }
            adapter.notifyDataSetChanged();
            if(count==0)toast("没有未缓存章节");
        }));
        l.addView(button("加入下载队列",()->{
            ArrayList<Integer> selected=new ArrayList<>();
            for(int i=0;i<checked.length;i++)if(checked[i]&&!library.cached(c.ids.get(i)))selected.add(i);
            if(selected.isEmpty()){toast("请先选择未缓存章节");return;}
            if(selected.size()>Library.MAX_DOWNLOAD_BATCH){toast("单次最多选择 "+Library.MAX_DOWNLOAD_BATCH+" 章");return;}
            enqueueDownloads(c,selected);
        }));
        showSheet(l,-1);
    }
    void confirmDownloadRights(Runnable proceed){
        AlertDialog confirm=new AlertDialog.Builder(this).setTitle("请确认下载权限")
            .setMessage("在线阅读不代表有权下载整书。下载会向书源网站发送请求，并在本机保存副本。请确认你有权下载所选章节，不得绕过付费或访问限制。")
            .setNeutralButton("查看声明",null).setNegativeButton("取消",null)
            .setPositiveButton("确认有权下载",(dialog,which)->proceed.run()).show();
        confirm.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener(v->showDisclaimer());
    }
    void enqueueDownloads(Catalog c,List<Integer> selected){
        confirmDownloadRights(()->enqueueAuthorized(c,selected));
    }
    private void enqueueAuthorized(Catalog c,List<Integer> selected){
        closePanel();LinearLayout progress=box(false);progress.setPadding(dp(24),dp(20),dp(24),dp(24));
        progress.addView(label("正在加入下载队列…",17,ink));showSheet(progress,-2);
        Dialog active=panel;active.setCancelable(false);
        task=worker.submit(()->{
            try{
                int added=library.enqueueDownloads(c,selected);
                downloadQueue.start();
                runOnUiThread(()->{
                    if(isDestroyed())return;if(panel==active)closePanel();
                    toast(added==0?"所选章节已缓存或已在队列中":"已加入 "+added+" 个章节");downloadManager();
                });
            }catch(Exception e){runOnUiThread(()->{if(!isDestroyed()){if(panel==active)closePanel();fail(e);}});}
        });
    }
    void downloadManager(){new DownloadPanel(this).show();}
    void modes(Catalog c){
        LinearLayout l=sheet("下载方式");
        l.addView(button("检测目录与修复缺章",()->inspectAgain(c)));
        String[] names={"下载全部章节","下载最新章节","下载未下载章节","下载指定章节范围","下载当前章节","下载当前章节及后续章节","下载前 100 章","下载前 500 章","下载全部剩余章节"};
        for(int i=0;i<names.length;i++){
            int mode=i;
            l.addView(button(names[i],()->{if(mode==3)range(c);else batch(c,mode,0,0);}));
        }
        l.addView(label("最新指目录末章。剩余从在读章节的下一章开始，未开始阅读则从第一章开始。所有方式均跳过已有缓存。",13,muted));
        displaySheet(l);
    }
    void range(Catalog c){
        LinearLayout l=sheet("按目录位置下载");
        EditText first=entry("起始位置，从 1 开始"),last=entry("结束位置，包含该章");
        for(EditText field:new EditText[]{first,last}){field.setInputType(InputType.TYPE_CLASS_NUMBER);l.addView(field);}
        l.addView(button("开始下载",()->{
            try{batch(c,3,Integer.parseInt(first.getText().toString()),Integer.parseInt(last.getText().toString()));}
            catch(NumberFormatException e){toast("请输入有效的起止位置");}
        }));
        displaySheet(l);
    }
    void batch(Catalog c,int mode,int first,int last){
        new CatalogReview(this,c,mode,first,last).fetch(false);
    }
    void alternate(Library.DownloadTask task){
        run("核对书架中的备用目录",()->{
            Catalog original=library.load(task.catalogId);
            Integer pos=original.positions.get(task.id);
            if(pos==null)throw new Source.Invalid("原目录已变更");
            List<Catalog> options=new ArrayList<>();
            for(String bookId:library.books()){
                if(bookId.equals(original.id)||!original.title.equals(library.str("title:"+bookId)))continue;
                try{
                    Catalog other=library.load(bookId);
                    if(original.sourceId.equals(other.sourceId))continue;
                    Library.match(original,pos,other);library.sourceForCatalog(other);options.add(other);
                }catch(Exception ignored){}
            }
            if(options.isEmpty())throw new Source.Invalid("请先从其他书源打开同一本书并阅读一章加入书架。换源需要唯一同名章节，不能只按序号匹配。");
            return options;
        },options->{
            LinearLayout l=sheet("选择备用书源");
            l.addView(label(task.bookTitle+" · "+task.chapterTitle,15,ink));
            for(Catalog other:options)l.addView(button(other.host+"  "+other.author,()->{
                run("切换书源",()->{library.setAlternate(task.id,other);downloadQueue.retry(task.id);return true;},ok->downloadManager());
            }));
            displaySheet(l);
        });
    }
    void read(Catalog c,int i){
        if(i<0||i>=c.ids.size())return;
        if(c==localCatalog){new LocalReading(this).start(c,i);return;}
        if(c.ids.get(i).equals(id)){closePanel();return;}
        run("打开 "+c.name(i),()->{
            String key=library.prepare(c,i);
            if(library.str("title:"+c.id).isEmpty())library.store(c);
            return key;
        },k->startChapter(c,i,k),e->chapterFailed(c,i,e));
    }
    void chapterFailed(Catalog c,int i,Exception e){
        if(isDestroyed()||isFinishing())return;
        AlertDialog.Builder alert=new AlertDialog.Builder(this).setTitle("章节加载失败")
            .setMessage(c.name(i)+"\n\n"+Repository.explain(e))
            .setPositiveButton("重试本章",(d,w)->read(c,i))
            .setNegativeButton("返回目录",(d,w)->catalog(c));
        if(!Repository.details(e).isEmpty())alert.setNeutralButton("诊断详情",(d,w)->
            new AlertDialog.Builder(this).setTitle("本次请求 · 查询参数已隐藏").setMessage(Repository.details(e)).setPositiveButton("关闭",null).show());
        alert.show();
    }
    void startChapter(Catalog c,int i,String key){
        closePanel();
        if(book!=null){navigation.remember();save();epoch++;book.close();book=null;id=null;list=null;back=-1;footnote=false;}
        currentBook=c;selected=i;
        String actual=library.cachedHost(key);
        if(!actual.isEmpty()&&!actual.equals(c.host))toast("本章来源 · "+actual);
        library.db.edit().putString("last:"+c.id,key).putLong("time:"+c.id,System.currentTimeMillis()).apply();
        prefs.edit().putString(key+"name",c.name(i)).apply();
        super.open(key);
        nearby.warm(library,c,i);
    }
    @Override String readerTitle(){return currentBook==null?super.readerTitle():currentBook.title;}
    @Override boolean onlineChapter(){return currentBook!=null;}
    @Override String bookmarkGroup(){return currentBook==null?id:currentBook.id;}
    @Override void jumpBookmark(JSONObject mark){
        String k=mark.optString("id");
        if(currentBook==null||k.equals(id)){super.jumpBookmark(mark);return;}
        int i=currentBook.ids.indexOf(k);
        if(i<0||!library.cached(k)){toast("此章节不在当前目录或缓存中");return;}
        pendingBookmark=mark;startChapter(currentBook,i,k);
    }
    @Override void toc(){if(currentBook==null)super.toc();else if(currentBook==localCatalog)new LocalReading(this).showChapters(currentBook,true);else catalog(currentBook);}
    @Override void pageEdge(int direction){
        if(currentBook==null){super.pageEdge(direction);return;}
        int to=selected+direction;
        if(to<0||to>=currentBook.ids.size()){super.pageEdge(direction);return;}
        read(currentBook,to);
    }
    @Override boolean onlineNav(LinearLayout l){
        Catalog c=currentBook;if(c==null)return false;
        LinearLayout row=box(true);round(row,card,14);l.addView(row);
        for(int delta:new int[]{-1,0,1}){
            int i=selected+delta;
            TextView t=action(delta==0?"目录":delta<0?"上一章":"下一章",()->{if(delta==0)toc();else read(c,i);});
            if(i<0||i>=c.ids.size()){t.setEnabled(false);t.setAlpha(.38f);}
            weight(row,t);
        }
        return true;
    }
}
