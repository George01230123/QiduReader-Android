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
    static final int SOURCE_FILE_LIMIT=2*1024*1024;
    Library library;
    DownloadQueue downloadQueue;
    Catalog currentBook;
    int selected;
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    volatile int request;
    volatile TextView runningStatus;
    final Set<Source.CallGroup> activeCallGroups=ConcurrentHashMap.newKeySet();
    Future<?> task;
    final Handler updateHandler=new Handler(Looper.getMainLooper());
    boolean updateBusy,autoQueued;
    ArrayList<Library.DownloadTask> downloadItems;
    BaseAdapter downloadAdapter;
    TextView downloadStatus;
    interface Job<T>{T run()throws Exception;}
    interface Done<T>{void show(T t)throws Exception;}

    @Override public void onCreate(Bundle state){
        library=new Library(this);
        downloadQueue=new DownloadQueue(library,this::refreshDownloadManager);
        super.onCreate(state);
        if(getIntent().getBooleanExtra("showSources",false))manage();
    }
    @Override protected void onDestroy(){request++;updateHandler.removeCallbacksAndMessages(null);worker.shutdownNow();for(Source.CallGroup calls:activeCallGroups)calls.cancel();activeCallGroups.clear();if(downloadQueue!=null)downloadQueue.close(library==null?null:library::close);else if(library!=null)library.close();super.onDestroy();}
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
    @Override void shelf(){currentBook=null;super.shelf();}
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
    @Override void extras(LinearLayout parent){
        sourceStatus=button("",this::manage);
        sourceStatus.setTextSize(15);
        refreshSourceStatus();
        parent.addView(sourceStatus,-1,-2);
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
        if(isDestroyed()||isFinishing())return;
        AlertDialog.Builder alert=new AlertDialog.Builder(this).setTitle("未能完成").setMessage(message)
            .setPositiveButton("知道了",null);
        if(e instanceof Repository.Failure)alert.setNeutralButton("诊断详情",(d,i)->
            new AlertDialog.Builder(this).setTitle("本次请求 · 链接可能含私密参数，请勿直接分享")
                .setMessage(((Repository.Failure)e).details).setPositiveButton("关闭",null).show());
        alert.show();
    }
    <T>void run(String title,Job<T> work,Done<T> done){
        closePanel();
        LinearLayout l=box(false);l.setPadding(dp(24),dp(20),dp(24),dp(24));
        TextView status=label(title+"…",17,ink);runningStatus=status;l.addView(status);
        int n=++request;
        l.addView(action("取消",()->panel.cancel()));
        showSheet(l,-2);
        Dialog progress=panel;
        Source.CallGroup calls=new Source.CallGroup();activeCallGroups.add(calls);
        progress.setOnCancelListener(d->{request++;runningStatus=null;if(task!=null)task.cancel(true);calls.cancel();activeCallGroups.remove(calls);});
        task=worker.submit(()->{
            Source.enterCallGroup(calls);
            try{
                T result=work.run();
                runOnUiThread(()->{
                    if(request!=n||panel!=progress||!progress.isShowing())return;
                    runningStatus=null;closePanel();try{done.show(result);}catch(Exception e){fail(e);}
                });
            }catch(Exception e){
                runOnUiThread(()->{if(request==n&&panel==progress&&progress.isShowing()){runningStatus=null;closePanel();fail(e);}});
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
        ScrollView wrap=new ScrollView(this);wrap.addView(l);showSheet(wrap,-2);
    }
    TextView button(String text,Runnable fn){
        TextView t=action(text,fn);round(t,card,12);return t;
    }
    EditText entry(String hint){
        EditText e=new EditText(this);e.setTextColor(ink);e.setHintTextColor(muted);e.setHint(hint);
        e.setSingleLine();e.setMinHeight(dp(50));return e;
    }
    void manage(){
        refreshSourceStatus();
        LinearLayout l=sheet("书源管理");
        l.addView(label("导入书源后点「找书」搜索书名。没有规则文件时，可先试读下方示例。",14,ink));
        LinearLayout bar=box(true);l.addView(bar);
        weight(bar,action("本地 JSON",()->{
            closePanel();startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),71);
        }));
        weight(bar,action("粘贴 / 网址",this::paste));
        LinearLayout actions=box(true);l.addView(actions);
        weight(actions,action("书源仓库",this::repositories));
        weight(actions,action("导出规则 JSON",this::exportBackup));
        List<Library.SourceEntry> all=library.sources();
        String demoId=Library.sourceId(Source.DEMO,"栖读示例 · 离线");
        boolean hasDemo=false;for(Library.SourceEntry source:all)if(source.id.equals(demoId)){hasDemo=true;break;}
        if(!hasDemo)l.addView(button("试用离线示例《雨停以后》",()->parse(Demo.json)));
        l.addView(label("共 "+all.size()+" / "+Library.MAX_SOURCES+" 个 · 统计仅记录主动请求并保存在本地。CSS 基础规则可用，脚本规则会被拒绝。",13,muted));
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
                    Switch toggle=new Switch(FullMain.this);toggle.setId(1);toggle.setTextColor(ink);toggle.setMinHeight(dp(48));weight(top,toggle);
                    top.addView(action("移除",()->{}));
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
                ((TextView)item.getChildAt(1)).setText((entry.group.isEmpty()?"未分组":entry.group)+" · "+entry.host);
                Library.SourceStats stats=statsBySource.get(entry.id);
                ((TextView)item.getChildAt(2)).setText(stats==null?"暂无网页请求记录":stats.summary());
                return item;
            }
        };
        ListView sourceList=new ListView(this);sourceList.setDivider(null);sourceList.setAdapter(adapter);
        l.addView(sourceList,new LinearLayout.LayoutParams(-1,0,1));
        filter.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable s){
                String query=s.toString().trim().toLowerCase(Locale.ROOT);visible.clear();
                for(Library.SourceEntry entry:all)if(query.isEmpty()||entry.name.toLowerCase(Locale.ROOT).contains(query)
                    ||entry.host.contains(query)||entry.group.toLowerCase(Locale.ROOT).contains(query))visible.add(entry);
                adapter.notifyDataSetChanged();
            }
        });
        if(!all.isEmpty())l.addView(button("去找书",this::search));
        l.addView(label("只导入你信任且有权使用的书源。当前不会执行脚本或访问本地文件。",13,muted));
        showSheet(l,-1);
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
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
        run("检查书源",()->Source.read(getContentResolver().openInputStream(data.getData()),SOURCE_FILE_LIMIT),this::parse);
    }
    void exportBackup(){
        Intent save=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json").putExtra(Intent.EXTRA_TITLE,"qidu-sources.json");
        startActivityForResult(save,72);
    }
    Repository repository(){return new Repository(okhttp3.Dns.SYSTEM,getSystemService(android.net.ConnectivityManager.class));}
    void repositories(){
        LinearLayout l=sheet("书源仓库");
        l.addView(label("保存 HTTPS JSON 仓库地址。更新时会先检查内容，再由你确认导入。",14,ink));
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
        TreeSet<String> repos=new TreeSet<>(library.db.getStringSet("sourceRepos",Collections.emptySet()));
        if(repos.isEmpty())l.addView(label("还没有仓库。你也可以直接导入单个书源文件。",13,muted));
        for(String url:repos){
            LinearLayout row=box(true);l.addView(row);
            weight(row,label(HttpUrl.get(url).host(),14,ink));
            row.addView(action("更新",()->new AlertDialog.Builder(this).setTitle("读取书源仓库？")
                .setMessage("将从 "+HttpUrl.get(url).host()+" 下载 JSON。下载内容不会自动执行脚本，也不会自动保存。")
                .setNegativeButton("取消",null).setPositiveButton("继续",(d,w)->run("读取书源仓库",()->review(repository().load(url)),Runnable::run)).show()));
            row.addView(action("移除",()->{
                Set<String> next=new LinkedHashSet<>(library.db.getStringSet("sourceRepos",Collections.emptySet()));next.remove(url);
                library.db.edit().putStringSet("sourceRepos",next).apply();repositories();
            }));
        }
        displaySheet(l);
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
                    .setPositiveButton("继续",(d,i)->run("下载规则",()->review(repository().load(s)),Runnable::run)).show();
            }catch(Exception e){fail(e);}
        }));displaySheet(l);
    }
    void parse(String json){
        run("校验规则",()->{
            if(json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>SOURCE_FILE_LIMIT)throw new Source.Invalid("书源文件超过 2 MiB 限制");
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
            if(a.length()==0||a.length()>2000)throw new Source.Invalid("一次最多导入 2000 个书源");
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
        return review(result.good,result.total,result.reason);
    }
    Runnable review(Map<String,Source> good,int scanned,String reason)throws Exception{
            long total=library.sourceCount();
            StringBuilder msg=new StringBuilder("启用后，搜索词和阅读请求会发送至所选网站。\n");
            for(Source s:good.values()){
                boolean exists=library.sourceEntry(s.id)!=null;
                if(!exists)total++;
                msg.append("\n").append(s.name).append(exists?"（更新）":"").append("\n").append(s.group.isEmpty()?"未分组":s.group)
                    .append(" · ").append(s.host).append("\n");
            }
            if(total>Library.MAX_SOURCES)throw new Source.Invalid("最多保存 "+Library.MAX_SOURCES+" 个书源");
            if(good.size()<scanned)msg.append("\n跳过重复、超限或不支持的规则 ").append(scanned-good.size()).append(" 条 ").append(reason);
            return (Runnable)()->new AlertDialog.Builder(this).setTitle("导入 "+good.size()+" 个书源？")
                .setMessage(msg).setNegativeButton("取消",null).setPositiveButton("导入",(d,i)->{
                    run("保存书源",()->{library.saveSources(good.values(),true);return good.size();},count->{toast("已保存 "+count+" 个书源");manage();});
                }).show();
    }
    String lastQuery="";
    void search(){
        ArrayList<Library.SourceEntry> enabled=new ArrayList<>();
        for(Library.SourceEntry entry:library.sources())if(entry.enabled)enabled.add(entry);
        if(enabled.isEmpty()){manage();toast("请先添加或启用书源");return;}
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
            run("搜索 "+source.name,()->{Source s=library.source(sourceId);return s.rows(s.query(key),false);},
                hits->results(sourceId,hits));
        };
        query.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        query.setOnEditorActionListener((v,i,e)->{if(i==3){go.run();return true;}return false;});
        l.addView(choices);l.addView(button("搜索",go));l.addView(action("管理书源",this::manage));displaySheet(l);
    }
    void aggregate(List<String> sourceIds,String key){
        if(sourceIds.size()>50){toast("单次多源搜索最多 50 个来源。请先停用部分书源，或逐个搜索");return;}
        run("搜索 "+sourceIds.size()+" 个书源",()->{
            final int taskId=request;final TextView status=runningStatus;
            ExecutorService pool=Executors.newFixedThreadPool(3);
            CompletionService<Map.Entry<String,JSONArray>> completed=new ExecutorCompletionService<>(pool);
            Map<String,JSONArray> found=new LinkedHashMap<>();
            try{
                for(String sourceId:sourceIds)completed.submit(()->{
                    try{Source s=library.source(sourceId);return new AbstractMap.SimpleImmutableEntry<>(sourceId,s.rows(s.query(key),false));}
                    catch(Exception e){return new AbstractMap.SimpleImmutableEntry<>(sourceId,new JSONArray());}
                });
                int done=0,hits=0;ArrayList<String> finishedNames=new ArrayList<>();
                while(done<sourceIds.size()){
                    Map.Entry<String,JSONArray> result=completed.take().get();
                    found.put(result.getKey(),result.getValue());done++;hits+=result.getValue().length();
                    Library.SourceEntry source=library.sourceEntry(result.getKey());
                    finishedNames.add(source==null?result.getKey():source.name);
                    final String progress="已完成 "+done+" / "+sourceIds.size()+" 个来源，找到 "+hits+" 条候选结果\n"+String.join("、",finishedNames);
                    runOnUiThread(()->{if(request==taskId&&runningStatus==status&&status!=null)status.setText(progress);});
                }
                return found;
            }finally{pool.shutdownNow();}
        },this::grouped);
    }
    void results(String sourceId,JSONArray hits){grouped(Collections.singletonMap(sourceId,hits));}
    void grouped(Map<String,JSONArray> found){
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
        LinearLayout l=sheet("找到 "+groups.size()+" 本");
        if(!empty.isEmpty())l.addView(label("无结果或请求失败 · "+String.join("、",empty),13,muted));
        for(List<JSONObject> group:groups.values()){
            JSONObject hit=group.get(0);String title=hit.optString("name");
            TextView row=action(title+"   "+hit.optString("author"),()->{
                if(group.size()==1){details(hit);return;}
                LinearLayout choices=sheet(title);
                for(JSONObject option:group)choices.addView(action(domain(option),()->details(option)));
                choices.addView(button("返回结果",()->grouped(found)));displaySheet(choices);
            });
            row.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);l.addView(row);
            l.addView(label(group.size()>1?group.size()+" 个来源 · 点按选择":domain(hit),13,muted));
        }
        l.addView(button("重新搜索",this::search));displaySheet(l);
    }
    String domain(JSONObject hit){return HttpUrl.get(hit.optString("url")).host();}
    void details(JSONObject hit){
        String title=hit.optString("name"),url=hit.optString("url"),sourceId=hit.optString("sourceId");
        run("读取目录",()->{
            Library.Catalog cached=library.findCatalog(url,sourceId);
            if(cached!=null)return cached;
            Source source=library.source(sourceId.isEmpty()?domain(hit):sourceId);
            cached=library.findCatalog(url,source.id);
            if(cached!=null)return cached;
            return new Catalog(title,url,source.rows(url,true),source.id);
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
                    .setPositiveButton("移除",(d,i)->run("移除缓存",()->{library.remove(bid,prefs);return true;},b->{shelf();books();})).show();
                return true;
            });
            row.addView(action("目录",()->loadCatalog(bid)));
            l.addView(label(library.str("host:"+bid)+"  "+prefs.getString(k+"name",""),13,muted));
        }
        l.addView(button("去找书",this::search));displaySheet(l);
    }
    void loadCatalog(String bid){run("读取目录",()->library.load(bid),this::catalog);}
    void refresh(Catalog c){
        run("检查新章节",()->{
            Source source=library.sourceForCatalog(c);
            Catalog fresh=new Catalog(c.title,c.url,source.rows(c.url,true),source.id,c.id);
            String previous=library.str("last:"+c.id);
            if(!previous.isEmpty()&&!fresh.ids.contains(previous))throw new Source.Invalid("原章节链接已变化，保留旧目录");
            if(!previous.isEmpty())library.store(fresh);
            return fresh;
        },fresh->{
            if(currentBook!=null&&currentBook.id.equals(fresh.id)){currentBook=fresh;selected=fresh.ids.indexOf(id);}
            toast("目录共 "+fresh.ids.size()+" 章");catalog(fresh);
        });
    }
    void catalog(Catalog c){
        LinearLayout l=sheet(c.title);l.setGravity(Gravity.TOP);
        String last=library.str("last:"+c.id);
        LinearLayout info=box(true);l.addView(info);
        weight(info,label(c.host+" · "+c.ids.size()+" 章",13,muted));
        info.addView(action("选章下载",()->selectDownloadChapters(c)));
        info.addView(action("更新目录",()->refresh(c)));
        ListView view=new ListView(this);view.setDivider(null);
        view.setAdapter(new BaseAdapter(){
            public int getCount(){return c.ids.size();}
            public Object getItem(int i){return c.name(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){
                String k=c.ids.get(i);
                TextView row=label((last.equals(k)?"在读  ":"")+c.name(i)+(library.cached(k)?"   · 已缓存":""),16,last.equals(k)?accent:ink);
                row.setMinHeight(dp(52));return row;
            }
        });
        view.setOnItemClickListener((p,v,i,k)->read(c,i));
        view.setSelection(Math.max(0,c.ids.indexOf(last)-2));
        l.addView(view,new LinearLayout.LayoutParams(-1,0,1));showSheet(l,-1);
    }
    void selectDownloadChapters(Catalog c){
        closePanel();
        LinearLayout l=sheet("选择章节下载");
        l.addView(label("每批最多 "+Library.MAX_DOWNLOAD_BATCH+" 章，串行下载。暂停会在当前章节完成后生效。",13,muted));
        boolean[] checked=new boolean[c.ids.size()];
        ListView list=new ListView(this);list.setDivider(null);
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
                checked[i]=!library.cached(c.ids.get(i))&&count<Library.MAX_DOWNLOAD_BATCH;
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
    void enqueueDownloads(Catalog c,List<Integer> selected){
        closePanel();LinearLayout progress=box(false);progress.setPadding(dp(24),dp(20),dp(24),dp(24));
        progress.addView(label("正在加入下载队列…",17,ink));showSheet(progress,-2);
        Dialog active=panel;active.setCancelable(false);
        task=worker.submit(()->{
            try{
                int added=library.enqueueDownloads(c,selected);
                runOnUiThread(()->{
                    if(isDestroyed())return;if(panel==active)closePanel();
                    toast(added==0?"所选章节已缓存或已在队列中":"已加入 "+added+" 个章节");downloadManager();
                });
            }catch(Exception e){runOnUiThread(()->{if(!isDestroyed()){if(panel==active)closePanel();fail(e);}});}
        });
    }
    void downloadManager(){
        closePanel();LinearLayout l=sheet("下载管理");
        downloadStatus=label("",13,muted);l.addView(downloadStatus);
        LinearLayout controls=box(true);l.addView(controls);
        weight(controls,action("开始 / 继续",()->downloadQueue.resume()));
        weight(controls,action("暂停",()->downloadQueue.pause()));
        LinearLayout history=box(true);l.addView(history);
        weight(history,action("重试失败",()->downloadQueue.retryFailed()));
        weight(history,action("清除已完成",()->new AlertDialog.Builder(this).setTitle("清除已完成任务？")
            .setMessage("只清除下载历史记录，不删除已缓存章节。").setNegativeButton("取消",null)
            .setPositiveButton("清除",(d,w)->{library.clearCompletedDownloads();refreshDownloadManager();}).show()));
        downloadItems=new ArrayList<>(library.downloadTasks());
        ListView rows=new ListView(this);rows.setDivider(null);
        downloadAdapter=new BaseAdapter(){
            public int getCount(){return downloadItems.size();}
            public Object getItem(int position){return downloadItems.get(position);}
            public long getItemId(int position){return position;}
            public View getView(int position,View old,ViewGroup parent){
                LinearLayout row=old instanceof LinearLayout?(LinearLayout)old:box(false);
                if(row.getChildCount()==0){row.setPadding(dp(10),dp(6),dp(10),dp(6));row.addView(label("",15,ink));row.addView(label("",12,muted));}
                Library.DownloadTask item=downloadItems.get(position);
                String state=downloadState(item.state);
                ((TextView)row.getChildAt(0)).setText(item.bookTitle+" · "+item.chapterTitle+" · "+state);
                String detail=item.error.isEmpty()?"尝试 "+item.attempts+" 次":item.error;
                ((TextView)row.getChildAt(1)).setText(detail);
                return row;
            }
        };
        rows.setAdapter(downloadAdapter);l.addView(rows,new LinearLayout.LayoutParams(-1,0,1));
        l.addView(label("进度按章节计数。当前来源未提供可验证的字节进度，暂不显示速度或剩余时间。任务在应用运行期间串行处理，关闭应用后可手动继续。",12,muted));
        showSheet(l,-1);
        Dialog dialog=panel;BaseAdapter adapter=downloadAdapter;
        dialog.setOnDismissListener(d->{if(panel==d)panel=null;if(downloadAdapter==adapter){downloadAdapter=null;downloadItems=null;downloadStatus=null;}});
        refreshDownloadManager();
    }
    String downloadState(String state){
        switch(state){case Library.DOWNLOAD_QUEUED:return "待下载";case Library.DOWNLOAD_RUNNING:return "下载中";
            case Library.DOWNLOAD_PAUSED:return "已暂停";case Library.DOWNLOAD_FAILED:return "失败";case Library.DOWNLOAD_COMPLETED:return "已缓存";default:return state;}
    }
    void refreshDownloadManager(){
        runOnUiThread(()->{
            if(isDestroyed()||downloadItems==null||downloadAdapter==null)return;
            downloadItems.clear();downloadItems.addAll(library.downloadTasks());
            int completed=0,queued=0,paused=0,failed=0,running=0;
            for(Library.DownloadTask item:downloadItems){
                if(Library.DOWNLOAD_COMPLETED.equals(item.state))completed++;
                else if(Library.DOWNLOAD_QUEUED.equals(item.state))queued++;
                else if(Library.DOWNLOAD_PAUSED.equals(item.state))paused++;
                else if(Library.DOWNLOAD_FAILED.equals(item.state))failed++;
                else if(Library.DOWNLOAD_RUNNING.equals(item.state))running++;
            }
            downloadStatus.setText("共 "+downloadItems.size()+" 个章节 · 已缓存 "+completed+" · 待下载 "+queued+" · 下载中 "+running+" · 暂停 "+paused+" · 失败 "+failed);
            downloadAdapter.notifyDataSetChanged();
        });
    }
    void read(Catalog c,int i){
        if(i<0||i>=c.ids.size())return;
        if(c.ids.get(i).equals(id)){closePanel();return;}
        run("打开 "+c.name(i),()->{
            String key=library.prepare(c,i);
            if(library.str("title:"+c.id).isEmpty())library.store(c);
            return key;
        },k->startChapter(c,i,k));
    }
    void startChapter(Catalog c,int i,String key){
        closePanel();
        if(book!=null){save();epoch++;book.close();book=null;id=null;list=null;back=-1;footnote=false;}
        currentBook=c;selected=i;
        library.db.edit().putString("last:"+c.id,key).putLong("time:"+c.id,System.currentTimeMillis()).apply();
        prefs.edit().putString(key+"name",c.name(i)).apply();
        super.open(key);
    }
    @Override String bookmarkGroup(){return currentBook==null?id:currentBook.id;}
    @Override void jumpBookmark(JSONObject mark){
        String k=mark.optString("id");
        if(currentBook==null||k.equals(id)){super.jumpBookmark(mark);return;}
        int i=currentBook.ids.indexOf(k);
        if(i<0||!library.cached(k)){toast("此章节不在当前目录或缓存中");return;}
        pendingBookmark=mark;startChapter(currentBook,i,k);
    }
    @Override void toc(){if(currentBook==null)super.toc();else catalog(currentBook);}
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
