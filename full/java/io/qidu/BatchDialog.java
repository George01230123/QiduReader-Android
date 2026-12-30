// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.app.*;
import android.content.*;
import android.net.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;

/** Foreground check. One worker per host at most. Results contain no chapter bodies. */
final class BatchDialog {
    private final FullMain app;
    private final ConnectivityManager network;
    private final SharedPreferences prefs;
    private final Set<Source.CallGroup> active=ConcurrentHashMap.newKeySet();
    private final ExecutorService pool=Executors.newFixedThreadPool(3);
    private final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
    private final int[] counts=new int[BatchCheck.STAGES.length];
    private final Map<String,String> passed=new LinkedHashMap<>();
    private final Set<String> hosts=new HashSet<>();
    private final StringBuilder good=new StringBuilder(),bad=new StringBuilder();
    private volatile boolean stopped;
    private int total,done;
    private String title,chapter,marker;
    private Network wifi;
    private TextView status;
    private AlertDialog progress;

    BatchDialog(FullMain app){
        this.app=app;
        network=app.getSystemService(ConnectivityManager.class);
        prefs=app.getSharedPreferences("batch_check",Context.MODE_PRIVATE);
    }
    private EditText field(LinearLayout panel,String hint,String key){
        EditText edit=new EditText(app);
        edit.setSingleLine();edit.setHint(hint);edit.setText(prefs.getString(key,""));
        panel.addView(edit);return edit;
    }
    void show(){
        List<Library.SourceEntry> all=app.library.sources(),batch=BatchCheck.largestGroup(all);
        List<Library.SourceEntry> enabled=new ArrayList<>();
        for(Library.SourceEntry entry:all)if(entry.enabled)enabled.add(entry);
        LinearLayout panel=new LinearLayout(app);panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(42,8,42,8);
        Spinner scope=new Spinner(app);
        scope.setAdapter(new ArrayAdapter<>(app,android.R.layout.simple_spinner_dropdown_item,
            new String[]{"已启用 · "+enabled.size(),"同一更新时间最大批次 · "+batch.size(),"全部 · "+all.size()}));
        panel.addView(scope);
        EditText book=field(panel,"准确书名","title"),section=field(panel,"章节关键词（留空读首章）","chapter"),
            word=field(panel,"正文关键词（可选，如主角名）","marker");
        TextView note=new TextView(app);
        note.setText("仅在 Wi-Fi 下检测。所选范围内含停用书源时也会向其发送书名，不改变启停状态。逐条核对书名、目录和至少 300 个非空白字符的正文。请保持窗口打开，可能消耗较多流量。");
        panel.addView(note);
        ScrollView scroll=new ScrollGrip.Pane(app);scroll.addView(panel);
        AlertDialog dialog=new AlertDialog.Builder(app).setTitle("批量检测书源").setView(scroll)
            .setNegativeButton("取消",null).setNeutralButton("上次结果",(d,i)->report(prefs.getString("report","暂无结果")))
            .setPositiveButton("开始检测",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            title=book.getText().toString().trim();chapter=section.getText().toString().trim();marker=word.getText().toString().trim();
            if(title.isEmpty()||title.length()>200){book.setError("请输入 1 至 200 字的书名");return;}
            int n=scope.getSelectedItemPosition();
            List<Library.SourceEntry> selected=n==0?enabled:n==1?batch:all;
            wifi=network.getActiveNetwork();
            if(!connected()){note.setText("请先连接 Wi-Fi，关闭 VPN 后重试");return;}
            if(selected.isEmpty()){note.setText("所选范围没有书源");return;}
            prefs.edit().putString("title",title).putString("chapter",chapter).putString("marker",marker).apply();
            dialog.dismiss();start(selected);
        });
    }
    private boolean connected(){
        if(wifi==null||!wifi.equals(network.getActiveNetwork()))return false;
        NetworkCapabilities caps=network.getNetworkCapabilities(wifi);
        return caps!=null&&caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)&&caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN);
    }
    private void start(List<Library.SourceEntry> selected){
        total=selected.size();
        progress=new AlertDialog.Builder(app).setTitle("检测《"+title+"》").setMessage("准备检测 "+total+" 条")
            .setCancelable(false).setNegativeButton("停止检测",(d,i)->finish("已停止")).show();
        progress.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        status=progress.findViewById(android.R.id.message);
        Map<String,Queue<Library.SourceEntry>> groups=new LinkedHashMap<>();
        for(Library.SourceEntry e:selected)groups.computeIfAbsent(e.host,k->new ArrayDeque<>()).add(e);
        timer.scheduleWithFixedDelay(()->{if(!connected())app.runOnUiThread(()->finish("Wi-Fi 已变化"));},1,1,TimeUnit.SECONDS);
        for(Queue<Library.SourceEntry> queue:groups.values())submit(queue);
    }
    private void submit(Queue<Library.SourceEntry> queue){
        if(stopped||queue.isEmpty())return;
        pool.execute(()->{
            if(stopped)return;
            if(!connected()){app.runOnUiThread(()->finish("Wi-Fi 已变化"));return;}
            Library.SourceEntry e=queue.remove();
            Source.CallGroup calls=new Source.CallGroup(true);
            active.add(calls);
            if(stopped){active.remove(calls);return;}
            BatchCheck result=new BatchCheck();
            Source.enterCallGroup(calls);
            try{
                ScheduledFuture<?> deadline=timer.schedule(calls::cancel,60,TimeUnit.SECONDS);
                try{
                    String raw=app.library.sourceRaw(e.id);
                    result.fingerprint=Library.key(raw);
                    Source source=new Source(new JSONObject(raw));
                    result.check(Library.createAdapter(source),title,chapter,marker);
                }finally{deadline.cancel(false);}
            }catch(Exception error){
                result.detail=calls.isCancelled()?"超时":failure(error);
            }finally{
                Source.leaveCallGroup(calls);calls.cancel();active.remove(calls);
            }
            app.runOnUiThread(()->{
                if(stopped)return;
                if(!connected()){finish("Wi-Fi 已变化");return;}
                counts[result.stage]++;done++;
                boolean pass=result.stage==BatchCheck.PASS;
                if(pass){hosts.add(e.host);passed.put(e.id,result.fingerprint);}
                String line=e.name+" · "+e.host+" · "+BatchCheck.STAGES[result.stage]+" "+result.detail;
                (pass?good:bad).append(line).append('\n');
                status.setText(summary()+"\n"+line);
                if(done==total)finish("检测完成");else submit(queue);
            });
        });
    }
    private static String failure(Exception e){
        if(e instanceof Repository.Blocked)return "非公网地址";
        if(e instanceof Repository.DnsTimeout)return "DNS 超时";
        if(e instanceof java.net.UnknownHostException)return "域名解析失败";
        if(e instanceof javax.net.ssl.SSLException)return "TLS 失败";
        if(e instanceof java.io.InterruptedIOException)return "请求超时";
        if(e instanceof java.net.SocketException)return "连接失败";
        if(e instanceof Source.Invalid)return "响应或规则校验失败";
        return "请求异常";
    }
    private String summary(){
        StringBuilder text=new StringBuilder("已检 "+done+" / "+total+" · 可用 "+counts[BatchCheck.PASS]+" 条 · "+hosts.size()+" 个域名\n");
        for(int i=0;i<BatchCheck.PASS;i++)text.append(BatchCheck.STAGES[i]).append(' ').append(counts[i]).append(i%2==0?"    ":"\n");
        return text.toString();
    }
    void stop(){
        stopped=true;pool.shutdownNow();timer.shutdownNow();
        for(Source.CallGroup calls:active)calls.cancel();
        if(progress!=null)progress.dismiss();
    }
    private void finish(String reason){
        if(stopped)return;
        stop();
        String text=reason+" · "+java.text.DateFormat.getDateTimeInstance().format(new Date())+"\n《"+title+"》 · 章节 "+(chapter.isEmpty()?"首章":chapter)
            +" · 正文 "+(marker.isEmpty()?"不限":marker)+"\n"+summary()+"\n通过\n"+good+"\n未通过\n"+bad;
        prefs.edit().putString("report",text).putString("passed",done==total?new JSONObject(passed).toString():"{}").apply();report(text);
    }
    private void report(String text){
        ScrollView scroll=new ScrollGrip.Pane(app);
        TextView body=new TextView(app);
        body.setPadding(app.dp(20),app.dp(8),app.dp(20),app.dp(12));
        body.setText(text);scroll.addView(body);
        AlertDialog.Builder dialog=new AlertDialog.Builder(app).setTitle("批量检测结果").setView(scroll).setPositiveButton("关闭",null)
            .setNeutralButton("复制报告",(d,i)->app.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("书源检测",text)));
        if(text.startsWith("检测完成 · ")&&!text.contains(" · 可用 0 条 · "))
            dialog.setNegativeButton("仅启用可用源",(d,i)->confirm(text));
        dialog.show();
    }
    private void confirm(String text){
        boolean legacy=!prefs.contains("passed");
        app.run("核对通过名单",()->{
            JSONObject rules=legacy?PassedSources.legacy(text,app.library.sources(),app.library):new JSONObject(prefs.getString("passed","{}"));
            if(rules==null||rules.length()==0)throw new Source.Invalid("无法核对通过名单，请重新检测");
            return rules;
        },rules->new AlertDialog.Builder(app).setTitle("仅启用 "+rules.length()+" 条书源？")
            .setMessage((legacy?"旧报告按名称和域名匹配，未记录历史规则内容。\n":"")
                +"其他 "+(app.library.sourceCount()-rules.length())+" 条书源（含未检测的）将全部停用。保留书架和缓存。在线阅读和下载失败时自动向已启用的备用站点发送书名查找同章，可在目录关闭。")
            .setNegativeButton("取消",null).setPositiveButton("确认应用",(d,i)->app.run("更新书源",()->{
                PassedSources.apply(app.library,rules);
                app.library.db.edit().putBoolean("autoSwitch",true).apply();
                return rules.length();
            },n->{app.toast("已仅启用 "+n+" 条书源");app.manage();})).show());
    }
}
