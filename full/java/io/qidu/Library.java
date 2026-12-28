// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.content.*;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.*;
import java.util.*;

final class Library implements AutoCloseable {
    private final Context applicationContext;
    final SharedPreferences db;
    final File root;
    final SourceDatabase sourceHelper;
    final SQLiteDatabase sourceDb;
    final SourceRegistry sourceRegistry;
    static final int MAX_SOURCES=5000;
    static final int MAX_DOWNLOAD_BATCH=10000;
    static final int MAX_DOWNLOAD_TASKS=50000;
    static final int LIMIT=512*1024*1024;
    static final String DOWNLOAD_QUEUED="queued",DOWNLOAD_RUNNING="running",DOWNLOAD_PAUSED="paused",DOWNLOAD_FAILED="failed",DOWNLOAD_COMPLETED="completed";
    Library(Context context){
        applicationContext=context.getApplicationContext();
        root=new File(context.getFilesDir(),"online");
        root.mkdirs();
        db=context.getSharedPreferences("sources",0);
        sourceHelper=new SourceDatabase(context.getApplicationContext());
        sourceDb=sourceHelper.getWritableDatabase();
        SourceRegistry metadata;try{metadata=new SourceRegistry(context.getApplicationContext());}catch(IOException e){metadata=null;}
        sourceRegistry=metadata;
        migrateLegacySources();
    }
    @Override public synchronized void close(){sourceHelper.close();}
    static final class SourceDatabase extends SQLiteOpenHelper {
        SourceDatabase(Context context){super(context,"source_registry.db",null,4);}
        @Override public void onCreate(SQLiteDatabase database){
            database.execSQL("CREATE TABLE sources (id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, host TEXT NOT NULL, group_name TEXT NOT NULL, raw TEXT NOT NULL, enabled INTEGER NOT NULL, updated INTEGER NOT NULL)");
            database.execSQL("CREATE INDEX sources_host ON sources(host)");
            database.execSQL("CREATE INDEX sources_name ON sources(name)");
            database.execSQL("CREATE TABLE migration_meta (name TEXT PRIMARY KEY NOT NULL, value INTEGER NOT NULL)");
            createSourceStats(database);
            createDownloadTasks(database);
            extendDownloads(database);
        }
        @Override public void onUpgrade(SQLiteDatabase database,int oldVersion,int newVersion){
            database.execSQL("CREATE TABLE IF NOT EXISTS migration_meta (name TEXT PRIMARY KEY NOT NULL, value INTEGER NOT NULL)");
            if(oldVersion<2)createSourceStats(database);
            if(oldVersion<3)createDownloadTasks(database);
            if(oldVersion<4)extendDownloads(database);
        }
        static void extendDownloads(SQLiteDatabase database){
            database.execSQL("ALTER TABLE chapter_downloads ADD COLUMN host TEXT NOT NULL DEFAULT ''");
            database.execSQL("ALTER TABLE chapter_downloads ADD COLUMN ordinal INTEGER NOT NULL DEFAULT 0");
            database.execSQL("ALTER TABLE chapter_downloads ADD COLUMN replace_cache INTEGER NOT NULL DEFAULT 0");
            database.execSQL("ALTER TABLE chapter_downloads ADD COLUMN alternate TEXT NOT NULL DEFAULT ''");
            database.execSQL("CREATE INDEX downloads_order ON chapter_downloads(state,catalog_id,ordinal)");
            database.execSQL("CREATE INDEX downloads_book ON chapter_downloads(catalog_id,state,ordinal)");
            database.execSQL("CREATE TABLE chapter_hashes (chapter_id TEXT PRIMARY KEY, catalog_id TEXT NOT NULL, digest TEXT NOT NULL, source_id TEXT NOT NULL)");
            database.execSQL("CREATE INDEX body_duplicates ON chapter_hashes(catalog_id,digest)");
        }
        static void createSourceStats(SQLiteDatabase database){
            database.execSQL("CREATE TABLE source_stats (source_id TEXT PRIMARY KEY NOT NULL, requests INTEGER NOT NULL, successes INTEGER NOT NULL, failures INTEGER NOT NULL, total_latency_ms INTEGER NOT NULL, last_latency_ms INTEGER NOT NULL, last_success INTEGER NOT NULL, updated INTEGER NOT NULL)");
        }
        static void createDownloadTasks(SQLiteDatabase database){
            database.execSQL("CREATE TABLE chapter_downloads (chapter_id TEXT PRIMARY KEY NOT NULL, catalog_id TEXT NOT NULL, book_title TEXT NOT NULL, chapter_title TEXT NOT NULL, state TEXT NOT NULL, attempts INTEGER NOT NULL, error TEXT NOT NULL, created INTEGER NOT NULL, updated INTEGER NOT NULL)");
            database.execSQL("CREATE INDEX chapter_downloads_state_created ON chapter_downloads(state,created)");
        }
    }
    static final class SourceEntry {
        final String id,name,host,group;
        final boolean enabled;
        final long updated;
        SourceEntry(String id,String name,String host,String group,boolean enabled,long updated){
            this.id=id;this.name=name;this.host=host;this.group=group;this.enabled=enabled;this.updated=updated;
        }
    }
    static final class SourceStats {
        final long requests,successes,failures,averageLatencyMs,lastLatencyMs,updated;
        final boolean lastSuccess;
        SourceStats(long requests,long successes,long failures,long averageLatencyMs,long lastLatencyMs,boolean lastSuccess,long updated){
            this.requests=requests;this.successes=successes;this.failures=failures;
            this.averageLatencyMs=averageLatencyMs;this.lastLatencyMs=lastLatencyMs;
            this.lastSuccess=lastSuccess;this.updated=updated;
        }
        int successPercent(){return requests==0?0:(int)Math.round(successes*100.0/requests);}
        String summary(){return "累计网页请求 "+requests+" 次 · 获取成功率 "+successPercent()+"% · 平均耗时 "+averageLatencyMs+" ms · 最近 "+lastLatencyMs+" ms";}
    }
    static final class DownloadTask {
        final String id,catalogId,bookTitle,chapterTitle,state,error;
        String host="",alternate="";
        boolean replace;
        final int attempts;
        final long created,updated;
        DownloadTask(String id,String catalogId,String bookTitle,String chapterTitle,String state,int attempts,String error,long created,long updated){
            this.id=id;this.catalogId=catalogId;this.bookTitle=bookTitle;this.chapterTitle=chapterTitle;
            this.state=state;this.attempts=attempts;this.error=error;this.created=created;this.updated=updated;
        }
    }
    void migrateLegacySources(){
        if(DatabaseUtils.longForQuery(sourceDb,"SELECT COUNT(*) FROM migration_meta WHERE name='legacy_sources_v1' AND value=1",null)>0)return;
        ArrayList<SourceEntry> migrated=new ArrayList<>();
        Map<String,?> values=db.getAll();
        for(Map.Entry<String,?> item:values.entrySet()){
            if(!item.getKey().startsWith("src:")||!(item.getValue() instanceof String))continue;
            try{
                Source source=new Source(new JSONObject((String)item.getValue()));
                boolean enabled=db.getBoolean("enabled:"+source.host,true);
                migrated.add(new SourceEntry(source.id,source.name,source.host,source.group,enabled,System.currentTimeMillis()));
            }catch(Exception ignored){}
        }
        sourceDb.beginTransaction();
        try{
            for(SourceEntry entry:migrated){
                String raw=(String)values.get("src:"+entry.host);
                ContentValues row=new ContentValues();row.put("id",entry.id);row.put("name",entry.name);row.put("host",entry.host);
                row.put("group_name",entry.group);row.put("raw",raw);row.put("enabled",entry.enabled?1:0);row.put("updated",entry.updated);
                sourceDb.insertWithOnConflict("sources",null,row,SQLiteDatabase.CONFLICT_REPLACE);
            }
            ContentValues marker=new ContentValues();marker.put("name","legacy_sources_v1");marker.put("value",1);
            sourceDb.insertWithOnConflict("migration_meta",null,marker,SQLiteDatabase.CONFLICT_REPLACE);
            sourceDb.setTransactionSuccessful();
        }finally{sourceDb.endTransaction();}
        SharedPreferences.Editor clean=db.edit();
        for(SourceEntry entry:migrated)clean.remove("src:"+entry.host).remove("label:"+entry.host).remove("enabled:"+entry.host);
        clean.commit();
    }
    static String sourceId(String host,String name){
        try{
            byte[] digest=MessageDigest.getInstance("SHA-256").digest((host+"\n"+name).getBytes(StandardCharsets.UTF_8));
            StringBuilder id=new StringBuilder("src_");
            for(int i=0;i<16;i++)id.append(Character.forDigit((digest[i]&255)>>>4,16)).append(Character.forDigit(digest[i]&15,16));
            return id.toString();
        }catch(Exception e){throw new IllegalStateException(e);}
    }
    static String key(String link)throws Exception{
        byte[] hash=MessageDigest.getInstance("SHA-256").digest(link.getBytes(StandardCharsets.UTF_8));
        StringBuilder b=new StringBuilder("web_");
        for(int i=0;i<16;i++)b.append(Character.forDigit((hash[i]&255)>>>4,16)).append(Character.forDigit(hash[i]&15,16));
        return b.toString();
    }
    List<String> keys(String prefix){
        ArrayList<String> names=new ArrayList<>();
        for(String s:db.getAll().keySet())if(s.startsWith(prefix))names.add(s.substring(prefix.length()));
        Collections.sort(names);
        return names;
    }
    List<String> books(){
        List<String> list=keys("title:");
        list.sort((a,b)->Long.compare(db.getLong("time:"+b,0),db.getLong("time:"+a,0)));
        return list;
    }
    String str(String key){return db.getString(key,"");}
    List<SourceEntry> sources(){
        ArrayList<SourceEntry> out=new ArrayList<>();
        try(Cursor rows=sourceDb.query("sources",new String[]{"id","name","host","group_name","enabled","updated"},null,null,null,null,"name COLLATE NOCASE, id")){
            while(rows.moveToNext())out.add(new SourceEntry(rows.getString(0),rows.getString(1),rows.getString(2),rows.getString(3),rows.getInt(4)!=0,rows.getLong(5)));
        }
        return out;
    }
    List<String> sourceIds(){
        ArrayList<String> ids=new ArrayList<>();for(SourceEntry entry:sources())ids.add(entry.id);return ids;
    }
    SourceEntry sourceEntry(String id){
        try(Cursor rows=sourceDb.query("sources",new String[]{"id","name","host","group_name","enabled","updated"},"id=?",new String[]{id},null,null,null,"1")){
            if(rows.moveToFirst())return new SourceEntry(rows.getString(0),rows.getString(1),rows.getString(2),rows.getString(3),rows.getInt(4)!=0,rows.getLong(5));
        }
        return null;
    }
    String sourceRaw(String id){
        try(Cursor rows=sourceDb.query("sources",new String[]{"raw"},"id=?",new String[]{id},null,null,null,"1")){
            return rows.moveToFirst()?rows.getString(0):"";
        }
    }
    Source source(String id)throws Exception{
        SourceEntry entry=sourceEntry(id);
        if(entry==null){
            try(Cursor rows=sourceDb.query("sources",new String[]{"id","name","host","group_name","enabled","updated","raw"},"host=?",new String[]{id},null,null,"name COLLATE NOCASE","1")){
                if(rows.moveToFirst())entry=new SourceEntry(rows.getString(0),rows.getString(1),rows.getString(2),rows.getString(3),rows.getInt(4)!=0,rows.getLong(5));
            }
        }
        String raw=entry==null?db.getString("src:"+id,""):sourceRaw(entry.id);
        if(raw.isEmpty())throw new Source.Invalid("书源已移除，已缓存章节仍可阅读");
        if(entry!=null&&!entry.enabled)throw new Source.Invalid("书源已停用，已缓存章节仍可阅读");
        Source source=new Source(new JSONObject(raw));
        source.setRequestObserver((latencyMs,success)->recordSourceRequest(source.id,latencyMs,success));
        return source;
    }
    synchronized void saveSource(Source source,boolean enabled)throws Source.Invalid{
        saveSources(Collections.singletonList(source),enabled);
    }
    synchronized void saveSources(Collection<Source> incoming,boolean enabled)throws Source.Invalid{
        saveSources(incoming,enabled,"");
    }
    synchronized void saveSources(Collection<Source> incoming,boolean enabled,String origin)throws Source.Invalid{
        LinkedHashMap<String,Source> unique=new LinkedHashMap<>();for(Source source:incoming)unique.put(source.id,source);
        long count=DatabaseUtils.longForQuery(sourceDb,"SELECT COUNT(*) FROM sources",null);
        HashSet<String> existing=new HashSet<>();
        try(Cursor rows=sourceDb.query("sources",new String[]{"id"},null,null,null,null,null)){
            while(rows.moveToNext())existing.add(rows.getString(0));
        }
        long added=0;for(String id:unique.keySet())if(!existing.contains(id))added++;
        if(count+added>MAX_SOURCES)throw new Source.Invalid("最多保存 "+MAX_SOURCES+" 个书源");
        sourceDb.beginTransaction();
        try{
            long now=System.currentTimeMillis();
            for(Source source:unique.values()){
                if(existing.contains(source.id)&&!sourceRaw(source.id).equals(source.raw))sourceDb.delete("source_stats","source_id=?",new String[]{source.id});
                ContentValues row=new ContentValues();row.put("id",source.id);row.put("name",source.name);row.put("host",source.host);
                row.put("group_name",source.group);row.put("raw",source.raw);row.put("enabled",enabled?1:0);row.put("updated",now);
                if(sourceDb.insertWithOnConflict("sources",null,row,SQLiteDatabase.CONFLICT_REPLACE)==-1)
                    throw new Source.Invalid("书源保存失败，已回滚本次更新，原有数据保留");
            }
            sourceDb.setTransactionSuccessful();
        }finally{sourceDb.endTransaction();}
        if(sourceRegistry!=null)for(Source source:unique.values())try{sourceRegistry.remember(source,origin,System.currentTimeMillis());}catch(IOException ignored){}
    }
    WebsiteAdapter adapter(String id)throws Exception{return adapter(source(id));}
    private WebsiteAdapter adapter(Source source)throws Exception{return createAdapter(source);}
    static WebsiteAdapter createAdapter(Source source)throws Exception{
        if(CuratedWebsiteAdapter.supports(source))return new CuratedWebsiteAdapter(source);
        if(ShuhaigeWebsiteAdapter.supports(source))return new ShuhaigeWebsiteAdapter(source);
        return new LegadoWebsiteAdapter(source);
    }
    TocAudit inspectCatalog(Source source,String url)throws Exception{
          if(!CuratedWebsiteAdapter.supports(source)&&!ShuhaigeWebsiteAdapter.supports(source))return source.inspect(url);
        JSONArray rows=new JSONArray();for(WebsiteAdapter.Chapter chapter:adapter(source).catalog(url))rows.put(new JSONObject().put("name",chapter.title).put("url",chapter.url));
          TocAudit audit=TocAudit.analyze(rows);
          if(CuratedWebsiteAdapter.supports(source))audit.issue("B","此目录仅列公开免费章节；付费或需要授权的章节不会下载。");
          return audit;
    }
    private String chapterText(Source source,String title,String address)throws Exception{
        return CuratedWebsiteAdapter.supports(source)?adapter(source).chapter(title,address):source.downloadText(address);
    }
    void setSourceEnabled(String id,boolean enabled){
        ContentValues values=new ContentValues();values.put("enabled",enabled?1:0);values.put("updated",System.currentTimeMillis());
        sourceDb.update("sources",values,"id=?",new String[]{id});
    }
    synchronized void removeSource(String id){
        sourceDb.beginTransaction();
        try{
            markBuiltinMeta(BuiltinSources.REMOVED+id,System.currentTimeMillis());
            sourceDb.delete("source_stats","source_id=?",new String[]{id});
            sourceDb.delete("sources","id=?",new String[]{id});
            sourceDb.setTransactionSuccessful();
        }finally{sourceDb.endTransaction();}
    }
    /** Called by application startup, not by the data-only Library constructor. */
    synchronized int installBuiltins()throws Source.Invalid{return loadBuiltins(false);}
    synchronized int restoreBuiltins()throws Source.Invalid{return loadBuiltins(true);}
    private int loadBuiltins(boolean restore)throws Source.Invalid {
        try{return installBuiltins(BuiltinSources.read(applicationContext),restore);}
        catch(Source.Invalid error){throw error;}
        catch(IOException error){throw new Source.Invalid("无法读取内置书源清单，原有书源保持不变");}
    }
    private boolean hasBuiltinMeta(String name){
        return DatabaseUtils.longForQuery(sourceDb,"SELECT COUNT(*) FROM migration_meta WHERE name=?",new String[]{name})>0;
    }
    private void markBuiltinMeta(String name,long value){
        ContentValues metadata=new ContentValues();metadata.put("name",name);metadata.put("value",value);
        if(sourceDb.insertWithOnConflict("migration_meta",null,metadata,SQLiteDatabase.CONFLICT_REPLACE)==-1)
            throw new android.database.sqlite.SQLiteException("内置书源记录保存失败");
    }
    synchronized int installBuiltins(String json,boolean restore)throws Source.Invalid {
        BuiltinSources.Catalog catalog=BuiltinSources.parse(json);
        if(catalog.version.isEmpty())return 0;
        List<BuiltinSources.Entry> installed=new ArrayList<>();
        sourceDb.beginTransaction();
        try{
            long count=sourceCount(),now=System.currentTimeMillis();
            for(BuiltinSources.Entry entry:catalog.entries){
                Source source=entry.source;
                if(restore)sourceDb.delete("migration_meta","name=?",new String[]{BuiltinSources.REMOVED+source.id});
                if(sourceEntry(source.id)!=null||hasBuiltinMeta(BuiltinSources.REMOVED+source.id))continue;
                if(++count>MAX_SOURCES)throw new Source.Invalid("最多保存 "+MAX_SOURCES+" 个书源");
                ContentValues row=new ContentValues();row.put("id",source.id);row.put("name",source.name);row.put("host",source.host);
                row.put("group_name",source.group);row.put("raw",source.raw);row.put("enabled",entry.enabled?1:0);row.put("updated",now);
                if(sourceDb.insertWithOnConflict("sources",null,row,SQLiteDatabase.CONFLICT_IGNORE)==-1)
                    throw new Source.Invalid("内置书源保存失败，原有书源保持不变");
                markBuiltinMeta(BuiltinSources.INSTALLED+source.id,now);installed.add(entry);
            }
            markBuiltinMeta("builtin:version:"+catalog.version,now);
            sourceDb.setTransactionSuccessful();
        }catch(android.database.sqlite.SQLiteException error){throw new Source.Invalid("内置书源保存失败，已回滚本次安装");}
        finally{sourceDb.endTransaction();}
        if(sourceRegistry!=null)for(BuiltinSources.Entry entry:installed)try{
            sourceRegistry.remember(entry.source,"",System.currentTimeMillis());
            sourceRegistry.customize(entry.source.id,0,entry.category);
            sourceRegistry.checked(entry.source.id,SourceRegistry.VERIFIED,"内置适配：搜索、目录、正文已检测；实时可用性以请求结果为准",entry.checkedAt);
        }catch(IOException ignored){/* Metadata must not invalidate committed rules or user data. */}
        return installed.size();
    }
    long sourceCount(){return DatabaseUtils.longForQuery(sourceDb,"SELECT COUNT(*) FROM sources",null);}
    synchronized void recordSourceRequest(String id,long latencyMs,boolean success){
        if(id==null||id.isEmpty())return;
        long latency=Math.max(0,latencyMs);
        sourceDb.beginTransaction();
        try{
            try(Cursor source=sourceDb.query("sources",new String[]{"id"},"id=?",new String[]{id},null,null,null,"1")){
                if(!source.moveToFirst())return;
            }
            long requests=0,successes=0,failures=0,totalLatency=0;
            try(Cursor stats=sourceDb.query("source_stats",new String[]{"requests","successes","failures","total_latency_ms"},"source_id=?",new String[]{id},null,null,null,"1")){
                if(stats.moveToFirst()){
                    requests=stats.getLong(0);successes=stats.getLong(1);failures=stats.getLong(2);totalLatency=stats.getLong(3);
                }
            }
            requests=increment(requests);
            if(success)successes=increment(successes);else failures=increment(failures);
            totalLatency=latency>Long.MAX_VALUE-totalLatency?Long.MAX_VALUE:totalLatency+latency;
            ContentValues values=new ContentValues();values.put("source_id",id);values.put("requests",requests);
            values.put("successes",successes);values.put("failures",failures);values.put("total_latency_ms",totalLatency);
            values.put("last_latency_ms",latency);values.put("last_success",success?1:0);values.put("updated",System.currentTimeMillis());
            sourceDb.insertWithOnConflict("source_stats",null,values,SQLiteDatabase.CONFLICT_REPLACE);
            sourceDb.setTransactionSuccessful();
        }finally{sourceDb.endTransaction();}
    }
    static long increment(long value){return value==Long.MAX_VALUE?value:value+1;}
    SourceStats sourceStats(String id){
        try(Cursor rows=sourceDb.query("source_stats",new String[]{"requests","successes","failures","total_latency_ms","last_latency_ms","last_success","updated"},"source_id=?",new String[]{id},null,null,null,"1")){
            if(!rows.moveToFirst())return null;
            long requests=rows.getLong(0),total=rows.getLong(3);
            return new SourceStats(requests,rows.getLong(1),rows.getLong(2),requests==0?0:total/requests,rows.getLong(4),rows.getInt(5)!=0,rows.getLong(6));
        }
    }
    Map<String,SourceStats> sourceStats(){
        LinkedHashMap<String,SourceStats> out=new LinkedHashMap<>();
        try(Cursor rows=sourceDb.query("source_stats",new String[]{"source_id","requests","successes","failures","total_latency_ms","last_latency_ms","last_success","updated"},null,null,null,null,null)){
            while(rows.moveToNext()){
                long requests=rows.getLong(1),total=rows.getLong(4);
                out.put(rows.getString(0),new SourceStats(requests,rows.getLong(2),rows.getLong(3),requests==0?0:total/requests,rows.getLong(5),rows.getInt(6)!=0,rows.getLong(7)));
            }
        }
        return out;
    }
    synchronized int enqueueDownloads(Catalog catalog,Collection<Integer> indices)throws Exception{
        TreeSet<Integer> selected=new TreeSet<>();
        if(indices!=null)for(Integer index:indices)if(index!=null&&index>=0&&index<catalog.ids.size())selected.add(index);
        if(selected.size()>MAX_DOWNLOAD_BATCH)throw new Source.Invalid("单次最多加入 "+MAX_DOWNLOAD_BATCH+" 个章节");
        if(selected.isEmpty())return 0;
        if(str("title:"+catalog.id).isEmpty())store(catalog);
        long count=DatabaseUtils.longForQuery(sourceDb,"SELECT COUNT(*) FROM chapter_downloads",null);
        int added=0;long now=System.currentTimeMillis();sourceDb.beginTransaction();
        try{
            Map<String,String> existing=new HashMap<>();
            try(Cursor rows=sourceDb.rawQuery("SELECT chapter_id,state FROM chapter_downloads WHERE catalog_id=?",new String[]{catalog.id})){
                while(rows.moveToNext())existing.put(rows.getString(0),rows.getString(1));
            }
            for(int index:selected){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                String id=catalog.ids.get(index);
                String state=existing.get(id);
                if(cached(id))continue;
                if(state!=null){
                    if(DOWNLOAD_COMPLETED.equals(state)||DOWNLOAD_FAILED.equals(state)){
                        setDownloadState(id,DOWNLOAD_QUEUED,"");added++;
                    }
                    continue;
                }
                if(count++>=MAX_DOWNLOAD_TASKS)throw new Source.Invalid("下载历史已达到 "+MAX_DOWNLOAD_TASKS+" 条，请先清理已完成任务");
                sourceDb.execSQL("INSERT INTO chapter_downloads(chapter_id,catalog_id,book_title,chapter_title,state,attempts,error,created,updated,host,ordinal) VALUES(?,?,?,?,?,0,'',?,?,?,?)",
                    new Object[]{id,catalog.id,catalog.title,catalog.name(index),DOWNLOAD_QUEUED,now,now,catalog.rows.getJSONObject(index).optString("originHost",catalog.host),index});
                existing.put(id,DOWNLOAD_QUEUED);added++;
            }
            sourceDb.setTransactionSuccessful();
        }finally{sourceDb.endTransaction();}
        return added;
    }
    synchronized List<DownloadTask> downloadTasks(){
        ArrayList<DownloadTask> out=new ArrayList<>();
        try(Cursor rows=sourceDb.query("chapter_downloads",new String[]{"chapter_id","catalog_id","book_title","chapter_title","state","attempts","error","created","updated"},null,null,null,null,"CASE state WHEN 'running' THEN 0 WHEN 'queued' THEN 1 WHEN 'paused' THEN 2 WHEN 'failed' THEN 3 ELSE 4 END, created")){
            while(rows.moveToNext())out.add(new DownloadTask(rows.getString(0),rows.getString(1),rows.getString(2),rows.getString(3),rows.getString(4),rows.getInt(5),rows.getString(6),rows.getLong(7),rows.getLong(8)));
        }
        return out;
    }
    synchronized DownloadTask nextDownloadTask(){return claim(Collections.emptySet(),null,Collections.emptySet());}
    synchronized DownloadTask claim(Set<String> excludedHosts,String previousCatalog,Set<String> excludedIds){
        StringBuilder where=new StringBuilder("state='queued'");
        ArrayList<String> args=new ArrayList<>();
        for(String host:excludedHosts){where.append(" AND host<>?");args.add(host);}
        for(String id:excludedIds){where.append(" AND chapter_id<>?");args.add(id);}
        String select="SELECT chapter_id,catalog_id,book_title,chapter_title,attempts,created,host,replace_cache,alternate FROM chapter_downloads WHERE "+where;
        String order=" ORDER BY catalog_id,ordinal,rowid LIMIT 1";
        sourceDb.beginTransaction();
        try{
            // Seek past the previous book, then wrap, without sorting the entire pending queue.
            for(int pass=previousCatalog==null?1:0;pass<2;pass++){
                ArrayList<String> params=new ArrayList<>(args);
                if(pass==0)params.add(previousCatalog);
                try(Cursor rows=sourceDb.rawQuery(select+(pass==0?" AND catalog_id>?":"")+order,params.toArray(new String[0]))){
                    if(!rows.moveToFirst())continue;
                    long now=System.currentTimeMillis();
                    DownloadTask task=new DownloadTask(rows.getString(0),rows.getString(1),rows.getString(2),rows.getString(3),DOWNLOAD_RUNNING,rows.getInt(4)+1,"",rows.getLong(5),now);
                    task.host=rows.getString(6);task.replace=rows.getInt(7)!=0;task.alternate=rows.getString(8);
                    sourceDb.execSQL("UPDATE chapter_downloads SET state='running',attempts=attempts+1,error='',updated=? WHERE chapter_id=?",new Object[]{now,task.id});
                    sourceDb.setTransactionSuccessful();
                    return task;
                }
            }
            return null;
        }finally{sourceDb.endTransaction();}
    }
    synchronized void changeBook(String catalogId,String from,String to){
        sourceDb.execSQL("UPDATE chapter_downloads SET state=?,updated=? WHERE catalog_id=? AND state=?",new Object[]{to,System.currentTimeMillis(),catalogId,from});
    }
    synchronized void cancelTasks(boolean includeCompleted){
        sourceDb.delete("chapter_downloads",includeCompleted?null:"state<>'completed'",null);
    }
    synchronized void retryChapter(String id){
        sourceDb.execSQL("UPDATE chapter_downloads SET state='queued',error='',replace_cache=?,updated=? WHERE chapter_id=? AND state NOT IN ('running','queued')",
            new Object[]{cached(id)?1:0,System.currentTimeMillis(),id});
    }
    synchronized void setAlternate(String id,Catalog other)throws Exception{
        sourceDb.execSQL("UPDATE chapter_downloads SET alternate=?,host=? WHERE chapter_id=? AND state='failed'",new Object[]{other.id,other.host,id});
    }
    synchronized void completeDownload(String id){setDownloadState(id,DOWNLOAD_COMPLETED,"");}
    synchronized void failDownload(String id,String error){setDownloadState(id,DOWNLOAD_FAILED,error);}
    synchronized void pauseDownload(String id){setDownloadState(id,DOWNLOAD_PAUSED,"");}
    synchronized void setDownloadState(String id,String state,String error){
        ContentValues values=new ContentValues();if(DOWNLOAD_COMPLETED.equals(state))values.put("replace_cache",0);values.put("state",state);values.put("error",error==null?"":error.substring(0,Math.min(240,error.length())));values.put("updated",System.currentTimeMillis());
        sourceDb.update("chapter_downloads",values,"chapter_id=?",new String[]{id});
    }
    synchronized void pauseQueuedDownloads(){setAllDownloadState(DOWNLOAD_QUEUED,DOWNLOAD_PAUSED,"",false);}
    synchronized void resumePausedDownloads(){setAllDownloadState(DOWNLOAD_PAUSED,DOWNLOAD_QUEUED,"",false);}
    synchronized void retryFailedDownloads(){setAllDownloadState(DOWNLOAD_FAILED,DOWNLOAD_QUEUED,"",false);}
    synchronized void recoverDownloadTasks(){
        try(Cursor rows=sourceDb.rawQuery("SELECT DISTINCT catalog_id FROM chapter_downloads WHERE host=''",null)){
            while(rows.moveToNext()){
                String id=rows.getString(0);
                sourceDb.execSQL("UPDATE chapter_downloads SET host=? WHERE catalog_id=?",new Object[]{str("host:"+id),id});
            }
        }
        setAllDownloadState(DOWNLOAD_RUNNING,DOWNLOAD_QUEUED,"上次下载中断，等待恢复",false);
    }
    synchronized boolean hasQueuedDownloads(){return DatabaseUtils.longForQuery(sourceDb,"SELECT COUNT(*) FROM chapter_downloads WHERE state='queued'",null)>0;}
    synchronized void clearCompletedDownloads(){sourceDb.delete("chapter_downloads","state=?",new String[]{DOWNLOAD_COMPLETED});}
    synchronized void setAllDownloadState(String from,String to,String error,boolean resetAttempts){
        ContentValues values=new ContentValues();values.put("state",to);values.put("error",error);values.put("updated",System.currentTimeMillis());if(resetAttempts)values.put("attempts",0);
        sourceDb.update("chapter_downloads",values,"state=?",new String[]{from});
    }
    String exportSources(int maxBytes)throws Exception{
        StringBuilder json=new StringBuilder("[");int bytes=1,count=0;
        try(Cursor rows=sourceDb.query("sources",new String[]{"raw"},null,null,null,null,"name COLLATE NOCASE, id")){
            while(rows.moveToNext()){
                String raw=rows.getString(0);int size=raw.getBytes(StandardCharsets.UTF_8).length+(count==0?0:1);
                if(bytes+size+1>maxBytes)throw new Source.Invalid("书源备份超过 2 MiB，请先减少已保存的书源再导出");
                if(count++>0)json.append(',');
                json.append(raw);bytes+=size;
            }
        }
        return json.append(']').toString();
    }
    Source sourceForCatalog(Catalog catalog)throws Exception{
        if(!catalog.sourceId.isEmpty())return source(catalog.sourceId);
        ArrayList<SourceEntry> matches=new ArrayList<>();
        for(SourceEntry entry:sources())if(entry.host.equals(catalog.host))matches.add(entry);
        if(matches.size()>1)throw new Source.Invalid("旧版目录未记录书源。此域名现有多份规则，请从搜索结果重新打开此书后再更新目录");
        if(matches.size()==1)return source(matches.get(0).id);
        return source(catalog.host);
    }
    static class Catalog {
        final String id; String title; final String host,url,sourceId;
        final JSONArray rows;
        String cover="",author="",intro="",latestChapter="",inspection="";
        Catalog report(String value){inspection=value;return this;}
        final Map<String,Integer> positions=new HashMap<>();
        Catalog metadata(String cover,String author){this.cover=cover;this.author=author;return this;}
        Catalog extendedMetadata(String intro,String latestChapter){
            this.intro=intro==null?"":intro;this.latestChapter=latestChapter==null?"":latestChapter;return this;
        }
        final ArrayList<String> ids=new ArrayList<>();
        Catalog(String title,String url,JSONArray rows)throws Exception{
            this(title,url,rows,"");
        }
        Catalog(String title,String url,JSONArray rows,String sourceId)throws Exception{
            this(title,url,rows,sourceId,null);
        }
        Catalog(String title,String url,JSONArray rows,String sourceId,String cacheId)throws Exception{
            this.title=title;this.url=url;this.rows=rows;this.sourceId=sourceId;
            host=Source.url(url,null).host();id=cacheId==null?key(sourceId.isEmpty()?url:sourceId+"\n"+url):cacheId;
            for(int i=0;i<rows.length();i++){
                String chapter=id+"_"+key(rows.getJSONObject(i).getString("url"));
                ids.add(chapter);positions.put(chapter,i);
            }
        }
        String name(int i){return rows.optJSONObject(i).optString("name");}
    }
    private final LinkedHashMap<String,Catalog> loaded=new LinkedHashMap<>(8,0.75f,true);
    private Catalog remember(Catalog c){
        loaded.put(c.id,c);
        if(loaded.size()>5)loaded.remove(loaded.keySet().iterator().next());
        return c;
    }
    synchronized Catalog load(String id)throws Exception{
        Catalog known=loaded.get(id);
        if(known!=null)return known;
        AtomicFile f=new AtomicFile(new File(root,id+".json"));
        JSONObject o=new JSONObject(new String(f.readFully(),StandardCharsets.UTF_8));
        return remember(new Catalog(o.getString("name"),o.getString("url"),o.getJSONArray("rows"),o.optString("sourceId",""),id)
            .metadata(o.optString("cover"),o.optString("author")).extendedMetadata(o.optString("intro"),o.optString("latestChapter")).report(o.optString("inspection")));
    }
    Catalog findCatalog(String url,String sourceId)throws Exception{
        if(sourceId.isEmpty())return null;
        String currentId=key(sourceId+"\n"+url);
        if(!str("title:"+currentId).isEmpty())return load(currentId);
        String oldId=key(url);
        if(!oldId.equals(currentId)&&!str("title:"+oldId).isEmpty()){
            Catalog old=load(oldId);
            if(!old.sourceId.isEmpty())return old.sourceId.equals(sourceId)?old:null;
            int matches=0;boolean sameSource=false;
            for(SourceEntry entry:sources())if(entry.host.equals(old.host)){matches++;sameSource|=entry.id.equals(sourceId);}
            if(matches==1&&sameSource){
                Catalog migrated=new Catalog(old.title,old.url,old.rows,sourceId,old.id)
                    .metadata(old.cover,old.author).extendedMetadata(old.intro,old.latestChapter).report(old.inspection);
                store(migrated);return migrated;
            }
        }
        return null;
    }
    synchronized void renameCatalog(String id,String title)throws Exception{
        Catalog c=load(id);c.title=title==null?"":title;store(c);
    }
    synchronized void store(Catalog c)throws Exception{
        byte[] data=new JSONObject().put("inspection",c.inspection).put("cover",c.cover).put("author",c.author).put("intro",c.intro).put("latestChapter",c.latestChapter).put("name",c.title).put("url",c.url).put("rows",c.rows).put("sourceId",c.sourceId)
            .toString().getBytes(StandardCharsets.UTF_8);
        space(data.length);
        if(data.length>8*1024*1024)throw new Source.Invalid("目录或缓存过大，请先清理在线书架");
        File target=new File(root,c.id+".json");
        long delta=data.length-target.length();
        // Keep the previous snapshot intact and surface a failed replacement to the caller.
        File next=new File(root,c.id+".json.new");
        try{
            try(FileOutputStream stream=new FileOutputStream(next)){
                stream.write(data);stream.getFD().sync();
            }
            Files.move(next.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{next.delete();}
        occupied+=delta;remember(c);
        db.edit().putString("title:"+c.id,c.title).putString("host:"+c.id,c.host)
            .putLong("time:"+c.id,System.currentTimeMillis()).apply();
    }
    boolean cached(String k){
        File target=new File(root,k);
        if(new File(target,"index").isFile())return true;
        File old=new File(root,k+".previous");
        if(!old.exists())return false;
        synchronized(this){
            if(!target.exists())old.renameTo(target);
            return new File(target,"index").isFile();
        }
    }
    static long bytes(File folder){
        if(folder.isFile())return folder.length();
        File[] ff=folder.listFiles();long n=0;
        if(ff!=null)for(File f:ff)n+=bytes(f);
        return n;
    }
    static void delete(File f){
        File[] files=f.listFiles();if(files!=null)for(File child:files)delete(child);
        f.delete();
    }
    synchronized void remove(String id,SharedPreferences reader){
        loaded.remove(id);occupied=-1;
        sourceDb.delete("chapter_hashes","catalog_id=?",new String[]{id});
        sourceDb.delete("chapter_downloads","catalog_id=?",new String[]{id});
        File[] files=root.listFiles(f->f.getName().startsWith(id));
        if(files!=null)for(File f:files)delete(f);
        SharedPreferences.Editor ed=reader.edit();
        for(String k:reader.getAll().keySet())if(k.startsWith(id))ed.remove(k);
        ed.apply();
        db.edit().remove("title:"+id).remove("host:"+id).remove("time:"+id).remove("last:"+id).apply();
    }
    private long occupied=-1;
    synchronized long usage(){
        if(occupied<0){
            File[] files=root.listFiles();
            if(files!=null)for(File f:files){
                if(f.getName().startsWith("tmp"))delete(f);
                if(f.getName().endsWith(".previous")){
                    File target=new File(root,f.getName().replace(".previous",""));
                    if(target.exists())delete(f);else f.renameTo(target);
                }
            }
            occupied=bytes(root);
        }
        return occupied;
    }
    static final long RESERVE=128L*1024*1024;
    static final class StorageFull extends Source.Invalid {
        StorageFull(){super("下载空间不足，缓存上限 512 MiB，需保留 128 MiB 可用空间");}
    }
    void space(long needed)throws Source.Invalid{
        if(usage()+needed>LIMIT||root.getUsableSpace()<RESERVE+needed)
            throw new StorageFull();
    }
    synchronized void storeComplete(Catalog fresh)throws Exception{
        if(fresh.ids.isEmpty())throw new Source.Invalid("目录为空");
        if(!str("title:"+fresh.id).isEmpty()){
            Catalog old=load(fresh.id);
            if(!fresh.positions.keySet().containsAll(old.ids))throw new Source.Invalid("目录缺章或链接已改变，已保留原目录，未开始下载");
        }
        store(fresh);
        sourceDb.beginTransaction();
        try(Cursor rows=sourceDb.rawQuery("SELECT chapter_id,ordinal,chapter_title FROM chapter_downloads WHERE catalog_id=?",new String[]{fresh.id})){
            while(rows.moveToNext()){
                String key=rows.getString(0);
                Integer i=fresh.positions.get(key);
                if(i!=null&&(rows.getInt(1)!=i||!fresh.name(i).equals(rows.getString(2))))
                    sourceDb.execSQL("UPDATE chapter_downloads SET ordinal=?,chapter_title=? WHERE chapter_id=?",new Object[]{i,fresh.name(i),key});
            }
            sourceDb.setTransactionSuccessful();
        }finally{sourceDb.endTransaction();}
    }
    static int match(Catalog original,int index,Catalog other)throws Source.Invalid{
        if(original.id.equals(other.id)||!original.title.trim().equals(other.title.trim())
            ||!original.author.isEmpty()&&!other.author.isEmpty()&&!original.author.equals(other.author))
            throw new Source.Invalid("书名或作者不匹配");
        String title=original.name(index).replaceAll("[\\s　]+","");
        if(title.isEmpty()||title.matches("(第)?[零〇一二三四五六七八九十百千万两0-9]+[章回节]?"))
            throw new Source.Invalid("章节标题缺少可核对的名称");
        int found=-1;
        for(int i=0;i<other.ids.size();i++)if(title.equals(other.name(i).replaceAll("[\\s　]+",""))){
            if(found!=-1)throw new Source.Invalid("备用目录存在同名章节");
            found=i;
        }
        if(found<0)throw new Source.Invalid("备用目录中找不到同名章节");
        return found;
    }
    private final Object[] locks=new Object[64];
    {Arrays.setAll(locks,i->new Object());}
    private Object lock(String id){return locks[id.hashCode()&63];}
    Source chapterSource(Catalog c,int index)throws Exception{
        JSONObject row=c.rows.getJSONObject(index);
        String origin=row.optString("originSource");
        if(origin.isEmpty())return sourceForCatalog(c);
        Source source=source(origin);
        Source.url(row.getString("url"),source.host);
        if(!source.host.equals(row.optString("originHost")))throw new Source.Invalid("补章书源已变更");
        return source;
    }
    String prepare(Catalog c,int index)throws Exception{return prepareForDownload(c,index,null);}
    String prepareForDownload(Catalog c,int index,String taskId)throws Exception{
        String k=c.ids.get(index);
        synchronized(lock(k)){
            if(!cached(k)){
                if(taskId!=null&&!downloadTaskActive(taskId))throw new InterruptedIOException();
                Source source=chapterSource(c,index);
                String address=c.rows.getJSONObject(index).getString("url");
                String text=chapterText(source,c.name(index),address);
                saveChapter(c,index,taskId,text,source.id,false);
            }
        }
        return k;
    }
    long downloadChapter(DownloadTask task)throws Exception{
        synchronized(lock(task.id)){
            if(!task.replace&&cached(task.id))return 0;
            Catalog c=load(task.catalogId);
            Integer index=c.positions.get(task.id);
            if(index==null)throw new Source.Invalid("目录已变更，找不到此章节");
            Catalog from=task.alternate.isEmpty()?c:load(task.alternate);
            int pos=from==c?index:match(c,index,from);
            synchronized(this){space(1024*1024);}
            Source actual=chapterSource(from,pos);
            String text=chapterText(actual,from.name(pos),from.rows.getJSONObject(pos).getString("url"));
            return saveChapter(c,index,task.id,text,actual.id,task.replace);
        }
    }
    synchronized long saveChapter(Catalog c,int index,String taskId,String text,String sourceId,boolean replace)throws Exception{
        String k=c.ids.get(index);
        if(Thread.currentThread().isInterrupted()||taskId!=null&&(!k.equals(taskId)||!downloadTaskActive(taskId)))
            throw new InterruptedIOException("任务已取消");
        if(!replace&&cached(k))return 0;
        // Foreground reading must reject error pages before they become durable offline content too.
        Source.validateChapter(c.name(index),text);
        boolean verify=taskId!=null||c.rows.getJSONObject(index).has("originSource");
        String digest=key(text.trim());
        if(verify&&DatabaseUtils.longForQuery(sourceDb,
            "SELECT COUNT(*) FROM chapter_hashes WHERE catalog_id=? AND digest=? AND chapter_id<>?",new String[]{c.id,digest,k})>0)
            throw new Source.Invalid("正文与本书其他章节重复，请核对书源");
        byte[] raw=(c.name(index)+"\n"+text).getBytes(StandardCharsets.UTF_8);
        space(raw.length*4L);
        File tmp=new File(root,"tmp"+UUID.randomUUID()),target=new File(root,k),backup=new File(root,k+".previous");
        if(!tmp.mkdir())throw new IOException("无法创建章节缓存");
        try{
            try(FileOutputStream out=new FileOutputStream(new File(tmp,"raw"))){out.write(raw);}
            Book.build(tmp,"chapter.txt","UTF-8");
            new File(tmp,"raw").delete();
            long delta=bytes(tmp)-bytes(target);
            space(Math.max(0,delta));
            boolean existed=target.exists();
            if(existed&&!target.renameTo(backup))throw new IOException("无法备份旧章节");
            if(!tmp.renameTo(target)){
                if(existed)backup.renameTo(target);
                throw new IOException("章节保存失败");
            }
            try{
                sourceDb.execSQL("INSERT OR REPLACE INTO chapter_hashes VALUES(?,?,?,?)",new Object[]{k,c.id,digest,sourceId});
            }catch(RuntimeException e){
                delete(target);if(existed)backup.renameTo(target);throw e;
            }
            if(existed)delete(backup);
            occupied+=delta;
            return text.getBytes(StandardCharsets.UTF_8).length;
        }finally{delete(tmp);}
    }
    boolean downloadTaskActive(String id){
        try(Cursor rows=sourceDb.query("chapter_downloads",new String[]{"state"},"chapter_id=?",new String[]{id},null,null,null,"1")){
            return rows.moveToFirst()&&DOWNLOAD_RUNNING.equals(rows.getString(0));
        }
    }
}
