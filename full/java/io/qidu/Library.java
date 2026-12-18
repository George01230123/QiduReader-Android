// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.content.*;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

final class Library {
    final SharedPreferences db;
    final File root;
    static final int LIMIT=64*1024*1024;
    Library(Context context){
        root=new File(context.getFilesDir(),"online");
        root.mkdirs();
        db=context.getSharedPreferences("sources",0);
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
    Source source(String host)throws Exception{
        if(str("src:"+host).isEmpty())throw new Source.Invalid("书源已移除，已缓存章节仍可阅读");
        if(!db.getBoolean("enabled:"+host,true))throw new Source.Invalid("书源已停用，已缓存章节仍可阅读");
        return new Source(new JSONObject(str("src:"+host)));
    }
    static class Catalog {
        final String id,title,host,url;
        final JSONArray rows;
        final ArrayList<String> ids=new ArrayList<>();
        Catalog(String title,String url,JSONArray rows)throws Exception{
            this.title=title;this.url=url;this.rows=rows;
            host=Source.url(url,null).host();id=key(url);
            for(int i=0;i<rows.length();i++)ids.add(id+"_"+key(rows.getJSONObject(i).getString("url")));
        }
        String name(int i){return rows.optJSONObject(i).optString("name");}
    }
    Catalog load(String id)throws Exception{
        AtomicFile f=new AtomicFile(new File(root,id+".json"));
        JSONObject o=new JSONObject(new String(f.readFully(),StandardCharsets.UTF_8));
        return new Catalog(o.getString("name"),o.getString("url"),o.getJSONArray("rows"));
    }
    synchronized void store(Catalog c)throws Exception{
        byte[] data=new JSONObject().put("name",c.title).put("url",c.url).put("rows",c.rows)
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
            String text=source(c.host).text(url);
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