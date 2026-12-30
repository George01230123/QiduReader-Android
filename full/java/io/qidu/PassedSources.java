// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.util.*;
import java.util.regex.*;
import org.json.JSONObject;

/** A completed run owns an immutable snapshot of the rules it passed. */
final class PassedSources {
    static JSONObject legacy(String report,List<Library.SourceEntry> all,Library library)throws Exception{
        // Old reports have no IDs. Accept only the complete fixed-format pass section.
        if(!report.startsWith("检测完成 · "))return null;
        Matcher totals=Pattern.compile("(?m)^已检 (\\d+) / (\\d+) · 可用 (\\d+) 条 · (\\d+) 个域名$").matcher(report);
        if(!totals.find()||!totals.group(1).equals(totals.group(2)))return null;
        int n=Integer.parseInt(totals.group(3));
        if(n==0||totals.find())return null;
        String[] parts=report.split("\\n通过\\n",-1);
        if(parts.length!=2)return null;
        String[] sections=parts[1].split("\\n未通过\\n",-1);
        if(sections.length!=2)return null;
        JSONObject passed=new JSONObject();
        for(String line:sections[0].trim().split("\\n")){
            Library.SourceEntry match=null;
            for(Library.SourceEntry e:all){
                String prefix=e.name+" · "+e.host+" · 可用 ";
                if(line.startsWith(prefix)&&line.substring(prefix.length()).matches("[0-9]+ 章 · .+ · [0-9]+ 字符")){
                    if(match!=null)return null;
                    match=e;
                }
            }
            if(match==null||passed.has(match.id))return null;
            passed.put(match.id,Library.key(library.sourceRaw(match.id)));
        }
        return passed.length()==n?passed:null;
    }

    static void apply(Library library,JSONObject passed)throws Exception{
        if(passed==null||passed.length()==0)throw new Source.Invalid("没有完整的通过名单，请重新检测");
        synchronized(library){
            library.sourceDb.beginTransaction();
            try{
                library.sourceDb.execSQL("UPDATE sources SET enabled=0 WHERE enabled<>0");
                Iterator<String> ids=passed.keys();
                while(ids.hasNext()){
                    String id=ids.next(),raw=library.sourceRaw(id);
                    if(raw.isEmpty()||!Library.key(raw).equals(passed.getString(id)))
                        throw new Source.Invalid("检测通过的规则已移除或变更，请重新检测");
                    library.sourceDb.execSQL("UPDATE sources SET enabled=1 WHERE id=?",new Object[]{id});
                }
                library.sourceDb.setTransactionSuccessful();
            }finally{library.sourceDb.endTransaction();}
        }
    }
}
