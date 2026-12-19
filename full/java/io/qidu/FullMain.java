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
    Library library;
    Catalog currentBook;
    int selected;
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    int request;
    Future<?> task;
    final Handler updateHandler=new Handler(Looper.getMainLooper());
    boolean updateBusy,autoQueued;
    interface Job<T>{T run()throws Exception;}
    interface Done<T>{void show(T t)throws Exception;}

    @Override public void onCreate(Bundle state){
        library=new Library(this);
        super.onCreate(state);
        if(getIntent().getBooleanExtra("showSources",false))manage();
    }
    @Override protected void onDestroy(){request++;updateHandler.removeCallbacksAndMessages(null);worker.shutdownNow();super.onDestroy();}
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
        worker.execute(()->{
            UpdateInfo update=null;Exception failure=null;
            try{update=fetchUpdate();}catch(Exception e){failure=e;}
            UpdateInfo found=update;boolean failed=failure!=null;
            runOnUiThread(()->{
                updateBusy=false;
                if(!failed&&found!=null&&hasWindowFocus()&&!busy&&book==null&&!isFinishing()&&!isDestroyed()&&prefs.getBoolean("automaticUpdateCheck",false))showUpdate(found,false);
            });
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
        List<String> hosts=library.keys("src:");
        int enabled=0;
        for(String host:hosts)if(library.db.getBoolean("enabled:"+host,true))enabled++;
        sourceStatus.setText(hosts.isEmpty()?"＋ 添加书源或试读示例":
            enabled==0?"书源全部停用 · 点此管理":"已启用 "+enabled+" / "+hosts.size()+" 个书源 · 管理");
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
        String message=e instanceof Source.Invalid?e.getMessage():
            e instanceof JSONException?"书源 JSON 格式不正确，或缺少必需字段":
            e instanceof java.net.UnknownHostException?"无法解析域名或目标为非公网地址":
            e instanceof java.io.InterruptedIOException?"请求超时，请稍后重试":
            "无法读取数据，请检查网络、证书或文件";
        if(!isDestroyed()&&!isFinishing())new AlertDialog.Builder(this).setTitle("未能完成").setMessage(message)
            .setPositiveButton("知道了",null).show();
    }
    <T>void run(String title,Job<T> work,Done<T> done){
        closePanel();
        LinearLayout l=box(false);l.setPadding(dp(24),dp(20),dp(24),dp(24));
        l.addView(label(title+"…",17,ink));
        int n=++request;
        l.addView(action("取消",()->panel.cancel()));
        showSheet(l,-2);
        Dialog progress=panel;
        progress.setOnCancelListener(d->{request++;if(task!=null)task.cancel(true);Source.client.dispatcher().cancelAll();});
        task=worker.submit(()->{
            try{
                T result=work.run();
                runOnUiThread(()->{
                    if(request!=n||panel!=progress||!progress.isShowing())return;
                    closePanel();try{done.show(result);}catch(Exception e){fail(e);}
                });
            }catch(Exception e){
                runOnUiThread(()->{if(request==n&&panel==progress&&progress.isShowing()){closePanel();fail(e);}});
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
        List<String> hosts=library.keys("src:");
        if(!hosts.contains(Source.DEMO))l.addView(button("试用离线示例《雨停以后》",()->parse(Demo.json)));
        l.addView(label("只导入可信且获授权的书源。支持简单 CSS 规则，不执行脚本。每个域名保留一份规则。",13,muted));
        for(String h:hosts){
            String title=library.str("label:"+h);
            LinearLayout item=box(true);l.addView(item);
            Switch toggle=new Switch(this);toggle.setText(title);toggle.setTextColor(ink);
            toggle.setChecked(library.db.getBoolean("enabled:"+h,true));toggle.setMinHeight(dp(48));
            toggle.setOnCheckedChangeListener((v,b)->{library.db.edit().putBoolean("enabled:"+h,b).apply();refreshSourceStatus();});
            weight(item,toggle);
            item.addView(action("移除",()->new AlertDialog.Builder(this).setTitle("移除 "+title+"？")
                .setMessage("已缓存的章节可以继续阅读。").setNegativeButton("取消",null)
                .setPositiveButton("移除",(d,i)->{
                    library.db.edit().remove("src:"+h).remove("label:"+h).remove("enabled:"+h).apply();manage();
                }).show()));
            l.addView(label(h,13,muted));
        }
        if(!hosts.isEmpty())l.addView(button("去找书",this::search));
        displaySheet(l);
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        if(code!=71){super.onActivityResult(code,result,data);return;}
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        if(!"content".equals(data.getData().getScheme())){toast("请选择系统文档");return;}
        run("检查书源",()->Source.read(getContentResolver().openInputStream(data.getData()),524288),this::parse);
    }
    void paste(){
        LinearLayout l=sheet("导入书源");EditText input=entry("粘贴 JSON 或 HTTPS 地址");
        input.setSingleLine(false);input.setMaxLines(5);l.addView(input);
        l.addView(button("检查来源",()->{
            String s=input.getText().toString().trim();
            if(s.startsWith("{")||s.startsWith("[")){parse(s);return;}
            try{
                HttpUrl u=Source.url(s,null);
                new AlertDialog.Builder(this).setTitle("从 "+u.host()+" 获取规则？")
                    .setMessage("仅下载这一次，不自动订阅。").setNegativeButton("取消",null)
                    .setPositiveButton("继续",(d,i)->run("下载规则",()->Source.fetch(u,524288),this::parse)).show();
            }catch(Exception e){fail(e);}
        }));displaySheet(l);
    }
    void parse(String json){
        run("校验规则",()->{
            if(json.length()>524288)throw new Source.Invalid("书源文件超过限制");
            int depth=0;boolean quoted=false;
            for(int i=0;i<json.length();i++){
                char ch=json.charAt(i);
                if(ch=='\\'&&quoted){i++;continue;}
                if(ch=='"')quoted=!quoted;
                if(!quoted&&(ch=='{'||ch=='[')&&++depth>20)throw new Source.Invalid("JSON 嵌套过深");
                if(!quoted&&(ch=='}'||ch==']')&&--depth<0)throw new Source.Invalid("JSON 格式错误");
                if(!quoted&&(ch=='\''||ch=='/'||ch=='#'))throw new Source.Invalid("请使用标准 JSON 格式");
            }
            if(depth!=0||quoted)throw new Source.Invalid("JSON 不完整");
            JSONArray a=json.trim().startsWith("[")?new JSONArray(json):new JSONArray().put(new JSONObject(json));
            if(a.length()==0||a.length()>50)throw new Source.Invalid("一次可导入 1 至 50 个书源");
            Map<String,Source> good=new LinkedHashMap<>();String reason="";
            for(int i=0;i<a.length();i++){
                try{Source s=new Source(a.getJSONObject(i));good.put(s.host,s);}
                catch(Exception e){if(reason.isEmpty())reason=e instanceof Source.Invalid?e.getMessage():"缺少必需字段";}
            }
            if(good.isEmpty())throw new Source.Invalid(reason);
            int total=library.keys("src:").size();
            StringBuilder msg=new StringBuilder("启用后，搜索词和阅读请求会发送至所选网站。\n");
            for(Source s:good.values()){
                boolean exists=!library.str("src:"+s.host).isEmpty();
                if(!exists)total++;
                msg.append("\n").append(s.name).append(exists?"（替换）":"").append("\n").append(s.host).append("\n");
            }
            if(total>50)throw new Source.Invalid("最多保存 50 个书源");
            if(good.size()<a.length())msg.append("\n跳过重复或不支持的规则 ").append(a.length()-good.size()).append(" 条 ").append(reason);
            return (Runnable)()->new AlertDialog.Builder(this).setTitle("导入 "+good.size()+" 个书源？")
                .setMessage(msg).setNegativeButton("取消",null).setPositiveButton("导入",(d,i)->{
                    SharedPreferences.Editor ed=library.db.edit();
                    for(Source s:good.values())ed.putString("src:"+s.host,s.raw).putString("label:"+s.host,s.name)
                        .putBoolean("enabled:"+s.host,true);
                    ed.apply();manage();
                }).show();
        },Runnable::run);
    }
    String lastQuery="";
    void search(){
        List<String> hosts=library.keys("src:");
        hosts.removeIf(h->!library.db.getBoolean("enabled:"+h,true));
        if(hosts.isEmpty()){manage();toast("请先添加或启用书源");return;}
        LinearLayout l=sheet("找书");
        EditText query=entry("书名或作者");l.addView(query);
        RadioGroup choices=new RadioGroup(this);
        l.addView(label("关键词只会发给选中的书源",13,muted));
        String preferred=library.str("preferred");
        for(String h:hosts){
            RadioButton item=new RadioButton(this);item.setId(View.generateViewId());
            item.setText(library.str("label:"+h)+"\n"+h);item.setTextColor(ink);item.setTag(h);
            item.setMinHeight(dp(56));choices.addView(item);if(h.equals(preferred))choices.check(item.getId());
        }
        if(choices.getCheckedRadioButtonId()==-1)choices.check(choices.getChildAt(0).getId());
        if(hosts.size()==1&&hosts.get(0).equals(Source.DEMO)&&lastQuery.isEmpty())query.setText("雨停");
        else query.setText(lastQuery);
        if(hosts.size()>1&&hosts.size()<=5){
            RadioButton all=new RadioButton(this);all.setId(View.generateViewId());
            all.setText("同时查以上 "+hosts.size()+" 个书源");all.setTextColor(ink);all.setTag("*");
            all.setMinHeight(dp(52));choices.addView(all);
        }
        Runnable go=()->{
            String key=query.getText().toString().trim();
            if(key.isEmpty()||key.length()>80){toast("请输入 1 至 80 个字");return;}
            String host=(String)choices.findViewById(choices.getCheckedRadioButtonId()).getTag();
            lastQuery=key;
            if(host.equals("*")){
                new AlertDialog.Builder(this).setTitle("向以下来源发送本次搜索词？")
                    .setMessage(String.join("\n",hosts)).setNegativeButton("取消",null)
                    .setPositiveButton("搜索",(d,i)->aggregate(hosts,key)).show();
                return;
            }
            library.db.edit().putString("preferred",host).apply();
            run("搜索 "+host,()->{Source s=library.source(host);return s.rows(s.query(key),false);},
                hits->results(host,hits));
        };
        query.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        query.setOnEditorActionListener((v,i,e)->{if(i==3){go.run();return true;}return false;});
        l.addView(choices);l.addView(button("搜索",go));l.addView(action("管理书源",this::manage));displaySheet(l);
    }
    void aggregate(List<String> hosts,String key){
        run("搜索 "+hosts.size()+" 个书源",()->{
            ExecutorService pool=Executors.newFixedThreadPool(3);
            Map<String,Future<JSONArray>> jobs=new LinkedHashMap<>();
            Map<String,JSONArray> found=new LinkedHashMap<>();
            try{
                for(String host:hosts)jobs.put(host,pool.submit(()->{
                    Source s=library.source(host);return s.rows(s.query(key),false);
                }));
                for(String host:hosts){
                    try{found.put(host,jobs.get(host).get());}
                    catch(ExecutionException e){found.put(host,new JSONArray());}
                }
                return found;
            }finally{pool.shutdownNow();}
        },this::grouped);
    }
    void results(String host,JSONArray hits){grouped(Collections.singletonMap(host,hits));}
    void grouped(Map<String,JSONArray> found){
        Map<String,List<JSONObject>> groups=new LinkedHashMap<>();
        ArrayList<String> empty=new ArrayList<>();
        for(Map.Entry<String,JSONArray> e:found.entrySet()){
            JSONArray hits=e.getValue();if(hits.length()==0)empty.add(e.getKey());
            for(int i=0;i<hits.length();i++){
                JSONObject hit=hits.optJSONObject(i);
                String key=hit.optString("name")+"\n"+hit.optString("author");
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
        String title=hit.optString("name"),url=hit.optString("url");
        run("读取目录",()->{
            String key=Library.key(url);
            if(!library.str("title:"+key).isEmpty())return library.load(key);
            return new Catalog(title,url,library.source(domain(hit)).rows(url,true));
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
            Catalog fresh=new Catalog(c.title,c.url,library.source(c.host).rows(c.url,true));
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