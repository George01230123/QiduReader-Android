// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.content.Context;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** User source metadata kept outside the download database to preserve its schema. */
final class SourceRegistry {
    static final String VERIFIED="verified", SEARCH_OK="search_ok", FAILED="failed", UNTESTED="untested";
    private static final String FILE="source-adapter-metadata.v1.json";
    private static final int MAX_ENTRIES=20000, MAX_HISTORY=3, MAX_FILE=4*1024*1024;
    private final File file;
    private JSONObject data;
    SourceRegistry(Context context)throws IOException{
        file=new File(context.getFilesDir(),FILE);data=read();
    }
    private JSONObject read()throws IOException{
        if(!file.isFile())return empty();
        if(file.length()>MAX_FILE)throw new IOException("书源元数据超过限制");
        try(FileInputStream in=new FileInputStream(file);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>MAX_FILE)throw new IOException("书源元数据超过限制");out.write(b,0,n);}
            JSONObject obj=new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));
            if(obj.optInt("version")!=1||!(obj.opt("entries") instanceof JSONObject))throw new IOException("书源元数据格式错误");return obj;
        }catch(JSONException ex){throw new IOException("书源元数据格式错误",ex);}
    }
    private static JSONObject empty(){JSONObject obj=new JSONObject();try{obj.put("version",1);obj.put("entries",new JSONObject());}catch(JSONException ignored){}return obj;}
    private JSONObject entries(){return data.optJSONObject("entries");}
    synchronized JSONObject entry(String id){JSONObject value=entries().optJSONObject(id);try{return value==null?new JSONObject():new JSONObject(value.toString());}catch(JSONException ex){return new JSONObject();}}
    synchronized void remember(Source source,String origin,long time)throws IOException{
        rememberAll(Collections.singletonList(source),origin,time);
    }
    synchronized void rememberAll(Collection<Source> batch,String origin,long time)throws IOException{
        if(batch.isEmpty())return;
        JSONObject old=data;
        try{
            data=new JSONObject(old.toString());
            for(Source item:batch)updateEntry(item,origin,time);
            persist();
        }catch(JSONException ex){data=old;throw new IOException("书源元数据格式错误",ex);}
        catch(IOException ex){data=old;throw ex;}
    }
    private void updateEntry(Source source,String origin,long time)throws IOException{
        JSONObject all=entries(),old=all.optJSONObject(source.id);JSONArray history;
        try{history=old==null?new JSONArray():new JSONArray(old.optJSONArray("history")==null?"[]":old.optJSONArray("history").toString());}catch(JSONException ex){throw new IOException("书源版本记录格式错误",ex);}
        String digest=sha(source.raw);boolean changed=old==null||!digest.equals(old.optString("digest"));
        if(changed){JSONObject version=new JSONObject();try{version.put("digest",digest);version.put("recordedAt",Math.max(0,time));version.put("origin",safeOrigin(origin));}catch(JSONException ignored){}
            JSONArray next=new JSONArray();next.put(version);for(int i=0;i<history.length()&&next.length()<MAX_HISTORY;i++)next.put(history.optJSONObject(i));history=next;}
        JSONObject value;try{value=old==null?new JSONObject():new JSONObject(old.toString());}catch(JSONException ex){throw new IOException("书源元数据格式错误",ex);}
        try{value.put("id",source.id);value.put("name",source.name);value.put("host",source.host);value.put("digest",digest);value.put("origin",safeOrigin(origin));value.put("updatedAt",Math.max(0,time));
            if(changed){value.put("status",UNTESTED);value.remove("reason");}if(!value.has("priority"))value.put("priority",0);if(!value.has("category"))value.put("category",category(source.group));value.put("history",history);all.put(source.id,value);
        }catch(JSONException ex){throw new IOException("书源元数据更新失败",ex);}
    }
    synchronized void checked(String id,String status,String reason,long time)throws IOException{
        if(!VERIFIED.equals(status)&&!SEARCH_OK.equals(status)&&!FAILED.equals(status)&&!UNTESTED.equals(status))throw new IOException("无效检测状态");
        JSONObject value=entries().optJSONObject(id);if(value==null)throw new IOException("书源不存在");
        try{value.put("status",status);value.put("reason",sanitize(reason));value.put("checkedAt",Math.max(0,time));persist();}catch(JSONException ex){throw new IOException(ex);}
    }
    synchronized void customize(String id,int priority,String category)throws IOException{
        JSONObject value=entries().optJSONObject(id);if(value==null)throw new IOException("书源不存在");
        try{value.put("priority",Math.max(-100,Math.min(100,priority)));value.put("category",sanitize(category));persist();}catch(JSONException ex){throw new IOException(ex);}
    }
    synchronized String exportJson(){return data.toString();}
    synchronized void importJson(String json)throws IOException{
        if(json==null||json.length()>MAX_FILE)throw new IOException("书源元数据超过限制");JSONObject incoming;
        try{incoming=new JSONObject(json);if(incoming.optInt("version")!=1)throw new IOException("书源元数据版本不受支持");JSONObject candidate=incoming.optJSONObject("entries");if(candidate==null||candidate.length()>MAX_ENTRIES)throw new IOException("书源元数据格式错误");
            for(Iterator<String> it=candidate.keys();it.hasNext();){String id=it.next();JSONObject e=candidate.optJSONObject(id);if(e==null||!id.matches("src_[0-9a-f]{32}")||!id.equals(e.optString("id"))||!e.optString("digest").matches("[0-9a-f]{64}"))throw new IOException("书源元数据条目无效");}
            JSONObject safe=empty();for(Iterator<String> it=candidate.keys();it.hasNext();){String id=it.next();JSONObject e=candidate.getJSONObject(id),copy=new JSONObject();copy.put("id",id);copy.put("digest",e.getString("digest"));copy.put("name",sanitize(e.optString("name")));copy.put("host",sanitize(e.optString("host")));copy.put("origin",safeOrigin(e.optString("origin")));copy.put("priority",Math.max(-100,Math.min(100,e.optInt("priority"))));copy.put("category",sanitize(e.optString("category")));copy.put("updatedAt",Math.max(0,e.optLong("updatedAt")));copy.put("status",UNTESTED);copy.put("history",sanitizeHistory(e.optJSONArray("history")));safe.getJSONObject("entries").put(id,copy);}
            JSONObject previous=data;data=safe;try{persist();}catch(IOException ex){data=previous;throw ex;}
        }catch(JSONException ex){throw new IOException("书源元数据 JSON 无效",ex);}
    }
    private void persist()throws IOException{
        byte[] bytes=data.toString().getBytes(StandardCharsets.UTF_8);if(bytes.length>MAX_FILE)throw new IOException("书源元数据超过限制");File tmp=new File(file.getPath()+".tmp");
        try(FileOutputStream out=new FileOutputStream(tmp)){out.write(bytes);out.getFD().sync();}
        if(!tmp.renameTo(file)){if(file.exists()&&!file.delete()||!tmp.renameTo(file)){tmp.delete();throw new IOException("书源元数据保存失败");}}
    }
    private static String sha(String value){try{byte[] b=java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();}catch(Exception e){throw new AssertionError(e);}}
    private static String category(String group){String g=group==null?"":group;for(String c:new String[]{"玄幻奇幻","仙侠修真","都市小说","历史军事","科幻末世","游戏电竞","悬疑灵异","现代言情","古代言情","轻小说","同人小说","短篇网文","男频","女频","综合小说"})if(g.contains(c))return c;return "未分类";}
    private static String safeOrigin(String origin){try{okhttp3.HttpUrl u=okhttp3.HttpUrl.parse(origin==null?"":origin);return u==null?"":u.scheme()+"://"+u.host()+(u.encodedPath().equals("/")?"":u.encodedPath());}catch(Exception e){return "";}}
    private static JSONArray sanitizeHistory(JSONArray input)throws IOException{
        JSONArray out=new JSONArray();if(input==null)return out;if(input.length()>100)throw new IOException("书源版本记录超过限制");
        try{for(int i=0;i<input.length()&&out.length()<MAX_HISTORY;i++){JSONObject item=input.optJSONObject(i);if(item==null)continue;String digest=item.optString("digest");if(!digest.matches("[0-9a-f]{64}"))continue;
            out.put(new JSONObject().put("digest",digest).put("recordedAt",Math.max(0,item.optLong("recordedAt"))).put("origin",safeOrigin(item.optString("origin"))));}}
        catch(JSONException ex){throw new IOException("书源版本记录无效",ex);}return out;
    }
    private static String sanitize(String s){if(s==null)return "";return s.replaceAll("[\\p{Cc}\\p{Cf}]","").trim().substring(0,Math.min(300,s.replaceAll("[\\p{Cc}\\p{Cf}]","").trim().length()));}
}
