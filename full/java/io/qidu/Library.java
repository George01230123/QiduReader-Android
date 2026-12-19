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
import java.security.*;
import java.util.*;

final class Library implements AutoCloseable {
    final SharedPreferences db;
    final File root;
    final SourceDatabase sourceHelper;
    final SQLiteDatabase sourceDb;
    static final int MAX_SOURCES=5000;
    static final int LIMIT=64*1024*1024;
    Library(Context context){
        root=new File(context.getFilesDir(),"online");
        root.mkdirs();
        db=context.getSharedPreferences("sources",0);
        sourceHelper=new SourceDatabase(context.getApplicationContext());
        sourceDb=sourceHelper.getWritableDatabase();
        migrateLegacySources();
    }
    @Override public void close(){sourceHelper.close();}
    static final class SourceDatabase extends SQLiteOpenHelper {
        SourceDatabase(Context context){super(context,"source_registry.db",null,1);}
        @Override public void onCreate(SQLiteDatabase database){
            database.execSQL("CREATE TABLE sources (id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, host TEXT NOT NULL, group_name TEXT NOT NULL, raw TEXT NOT NULL, enabled INTEGER NOT NULL, updated INTEGER NOT NULL)");
            database.execSQL("CREATE INDEX sources_host ON sources(host)");
            database.execSQL("CREATE INDEX sources_name ON sources(name)");
            database.execSQL("CREATE TABLE migration_meta (name TEXT PRIMARY KEY NOT NULL, value INTEGER NOT NULL)");
        }
        @Override public void onUpgrade(SQLiteDatabase database,int oldVersion,int newVersion){
            database.execSQL("CREATE TABLE IF NOT EXISTS migration_meta (name TEXT PRIMARY KEY NOT NULL, value INTEGER NOT NULL)");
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
        return new Source(new JSONObject(raw));
    }
    synchronized void saveSource(Source source,boolean enabled)throws Source.Invalid{
        saveSources(Collections.singletonList(source),enabled);
    }
    synchronized void saveSources(Collection<Source> incoming,boolean enabled)throws Source.Invalid{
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
                ContentValues row=new ContentValues();row.put("id",source.id);row.put("name",source.name);row.put("host",source.host);
                row.put("group_name",source.group);row.put("raw",source.raw);row.put("enabled",enabled?1:0);row.put("updated",now);
                sourceDb.insertWithOnConflict("sources",null,row,SQLiteDatabase.CONFLICT_REPLACE);
            }
            sourceDb.setTransactionSuccessful();
        }finally{sourceDb.endTransaction();}
    }
    void setSourceEnabled(String id,boolean enabled){
        ContentValues values=new ContentValues();values.put("enabled",enabled?1:0);values.put("updated",System.currentTimeMillis());
        sourceDb.update("sources",values,"id=?",new String[]{id});
    }
    void removeSource(String id){sourceDb.delete("sources","id=?",new String[]{id});}
    long sourceCount(){return DatabaseUtils.longForQuery(sourceDb,"SELECT COUNT(*) FROM sources",null);}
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
        final String id,title,host,url,sourceId;
        final JSONArray rows;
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
            for(int i=0;i<rows.length();i++)ids.add(id+"_"+key(rows.getJSONObject(i).getString("url")));
        }
        String name(int i){return rows.optJSONObject(i).optString("name");}
    }
    Catalog load(String id)throws Exception{
        AtomicFile f=new AtomicFile(new File(root,id+".json"));
        JSONObject o=new JSONObject(new String(f.readFully(),StandardCharsets.UTF_8));
        return new Catalog(o.getString("name"),o.getString("url"),o.getJSONArray("rows"),o.optString("sourceId",""),id);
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
                Catalog migrated=new Catalog(old.title,old.url,old.rows,sourceId,old.id);store(migrated);return migrated;
            }
        }
        return null;
    }
    synchronized void store(Catalog c)throws Exception{
        byte[] data=new JSONObject().put("name",c.title).put("url",c.url).put("rows",c.rows).put("sourceId",c.sourceId)
            .toString().getBytes(StandardCharsets.UTF_8);
        if(data.length>2*1024*1024||bytes(root)+data.length>LIMIT)throw new Source.Invalid("目录或缓存过大，请先清理在线书架");
        AtomicFile file=new AtomicFile(new File(root,c.id+".json"));
        FileOutputStream stream=file.startWrite();
        try{stream.write(data);file.finishWrite(stream);}
        catch(IOException e){file.failWrite(stream);throw e;}
        db.edit().putString("title:"+c.id,c.title).putString("host:"+c.id,c.host)
            .putLong("time:"+c.id,System.currentTimeMillis()).apply();
    }
    boolean cached(String k){return new File(new File(root,k),"index").isFile();}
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
        File[] files=root.listFiles(f->f.getName().startsWith(id));
        if(files!=null)for(File f:files)delete(f);
        SharedPreferences.Editor ed=reader.edit();
        for(String k:reader.getAll().keySet())if(k.startsWith(id))ed.remove(k);
        ed.apply();
        db.edit().remove("title:"+id).remove("host:"+id).remove("time:"+id).remove("last:"+id).apply();
    }
    String prepare(Catalog c,int index)throws Exception{
        String k=c.ids.get(index);
        if(!cached(k)){
            String url=c.rows.getJSONObject(index).getString("url");
            String text=sourceForCatalog(c).text(url);
            synchronized(this){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                if(!cached(k)){
                    File tmp=new File(root,"tmp"+UUID.randomUUID());
                    if(!tmp.mkdir())throw new IOException();
                    try{
                        try(FileOutputStream out=new FileOutputStream(new File(tmp,"raw"))){
                            out.write((c.name(index)+"\n"+text).getBytes(StandardCharsets.UTF_8));
                        }
                        Book.build(tmp,"chapter.txt","UTF-8");
                        new File(tmp,"raw").delete();
                        if(bytes(root)>LIMIT)throw new Source.Invalid("缓存已达 64 MiB，请长按在线书架中的书移除缓存");
                        if(!tmp.renameTo(new File(root,k)))throw new IOException();
                    }finally{delete(tmp);}
                }
            }
        }
        return k;
    }
}
