// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.content.Context;
import java.io.*;
import java.util.*;
import org.json.*;

/** Packaged rules only. Loading never contacts a repository or a website. */
final class BuiltinSources {
    static final String ASSET="builtin-sources.json";
    static final int MAX_BYTES=2*1024*1024,MAX_ENTRIES=200;
    static final String REMOVED="builtin:removed:",INSTALLED="builtin:installed:";
    static final class Entry {
        final Source source;
        final String category;
        final long checkedAt;
        final boolean enabled;
        Entry(Source source,String category,long checkedAt,boolean enabled){
            this.source=source;this.category=category;this.checkedAt=checkedAt;this.enabled=enabled;
        }
    }
    static final class Catalog {
        final String version;
        final List<Entry> entries;
        final int skipped;
        Catalog(String version,List<Entry> entries,int skipped){this.version=version;this.entries=Collections.unmodifiableList(entries);this.skipped=skipped;}
    }
    private BuiltinSources(){}
    static String read(Context context)throws IOException {
        try(InputStream input=context.getAssets().open(ASSET)){return Source.read(input,MAX_BYTES);}
        catch(FileNotFoundException missing){return "";}
    }
    private static boolean passed(JSONObject checks,String key){
        Object value=checks.opt(key);
        return Boolean.TRUE.equals(value)||"passed".equals(value)||"success".equals(value);
    }
    static Catalog parse(String json)throws Source.Invalid {
        if(json==null||json.trim().isEmpty())return new Catalog("",new ArrayList<>(),0);
        if(json.length()>MAX_BYTES)throw new Source.Invalid("内置书源清单超过大小限制");
        try{
            JSONObject raw=new JSONObject(json);
            if(raw.optInt("schemaVersion")!=1)throw new Source.Invalid("内置书源清单版本不支持");
            String version=raw.optString("version","").trim();
            if(!version.matches("[A-Za-z0-9._-]{1,80}"))throw new Source.Invalid("内置书源版本标识无效");
            JSONArray sources=raw.optJSONArray("sources");
            if(sources==null||sources.length()>MAX_ENTRIES)throw new Source.Invalid("内置书源清单格式或数量无效");
            LinkedHashMap<String,Entry> unique=new LinkedHashMap<>();int skipped=0;
            for(int i=0;i<sources.length();i++){
                try{
                    JSONObject entry=sources.getJSONObject(i);
                    JSONObject checks=entry.optJSONObject("verification");
                    if(checks==null||!passed(checks,"search")||!passed(checks,"toc")||!passed(checks,"content")||checks.optLong("checkedAt",0)<=0){skipped++;continue;}
                    JSONObject rule=entry.optJSONObject("source");if(rule==null)rule=entry;
                    // Preserve adapter-specific fields such as curatedBooks and _builtinAdapter.
                    Source source=new Source(rule);
                    String category=entry.optString("category",rule.optString("bookSourceGroup","")).trim();
                    if(category.length()>160)category=category.substring(0,160);
                    if(!unique.containsKey(source.id))unique.put(source.id,new Entry(source,category,checks.getLong("checkedAt"),rule.optBoolean("enabled",true)));
                }catch(Exception invalid){skipped++;}
            }
            return new Catalog(version,new ArrayList<>(unique.values()),skipped);
        }catch(JSONException invalid){throw new Source.Invalid("内置书源 JSON 格式错误");}
    }
}
