package io.qidu;

import java.util.*;
import org.json.*;
import io.qidu.Library.Catalog;

/** Only insert within a gap bounded by two unique, matching subtitles. */
final class TocRepair {
    private static Map<String,Integer> anchors(JSONArray rows)throws Exception{
        Map<String,Integer> found=new HashMap<>();
        for(int i=0;i<rows.length();i++){
            String key=TocAudit.subtitle(rows.getJSONObject(i).getString("name"));
            if(key.length()>=2&&!key.matches("[0-9]+"))found.merge(key,i,(a,b)->-1);
        }
        return found;
    }
    static JSONArray merge(Catalog book,Catalog other)throws Exception{
        if(!book.title.trim().equals(other.title.trim())||book.sourceId.equals(other.sourceId)
            ||book.host.equals(other.host)||other.sourceId.isEmpty()
            ||!book.author.isEmpty()&&!other.author.isEmpty()&&!book.author.trim().equals(other.author.trim()))return book.rows;
        TocAudit primary=TocAudit.analyze(book.rows);
        JSONArray rows=primary.rows,alt=TocAudit.analyze(other.rows).rows,out=new JSONArray();
        Map<String,Integer> here=anchors(rows),there=anchors(alt);
        Map<Integer,List<JSONObject>> additions=new HashMap<>();
        Set<String> urls=new HashSet<>();
        for(int i=0;i<rows.length();i++)urls.add(rows.getJSONObject(i).getString("url"));
        int added=0;
        for(int[] gap:primary.gaps){
            int l=gap[0],r=gap[1];
            if(r!=l+1)continue;
            String left=rows.getJSONObject(l).getString("name"),right=rows.getJSONObject(r).getString("name");
            String a=TocAudit.subtitle(left),b=TocAudit.subtitle(right);
            if(here.getOrDefault(a,-1)!=l||here.getOrDefault(b,-1)!=r)continue;
            int start=there.getOrDefault(a,-1),end=there.getOrDefault(b,-1);
            int first=TocAudit.number(left),last=TocAudit.number(right);
            if(!TocAudit.volume(left).isEmpty()&&!TocAudit.volume(right).isEmpty()&&!TocAudit.volume(left).equals(TocAudit.volume(right)))continue;
            if(start<0||end-start!=last-first)continue;
            List<JSONObject> insert=new ArrayList<>();
            String volume=TocAudit.volume(left);
            for(int i=start;i<=end;i++){
                JSONObject row=alt.getJSONObject(i);
                String name=row.getString("name"),link=row.getString("url");
                String v=TocAudit.volume(name);
                if(!v.isEmpty()&&!volume.isEmpty()&&!v.equals(volume))break;
                if(!v.isEmpty())volume=v;
                if(TocAudit.number(name)!=first+i-start||row.has("originSource"))break;
                if(i==start)continue;
                if(i==end){
                    if(added+insert.size()+rows.length()<=10000){
                        additions.put(r,insert);added+=insert.size();
                    }
                    break;
                }
                String title=TocAudit.subtitle(name);
                if(there.getOrDefault(title,-1)!=i||here.containsKey(title)||!urls.add(link))break;
                Source.url(link,other.host);
                insert.add(new JSONObject(row.toString()).put("originHost",other.host).put("originSource",other.sourceId));
            }
        }
        if(added==0)return book.rows;
        for(int i=0;i<rows.length();i++){
            if(additions.containsKey(i))for(JSONObject row:additions.get(i))out.put(row);
            out.put(rows.getJSONObject(i));
        }
        return out;
    }
    // Preserve bookmarked URLs and previously repaired rows when the live source shrinks.
    static JSONArray retain(Catalog old,JSONArray fresh)throws Exception{
        Set<String> urls=new HashSet<>();
        for(int i=0;i<fresh.length();i++)urls.add(fresh.getJSONObject(i).getString("url"));
        Map<String,List<JSONObject>> before=new HashMap<>();
        List<JSONObject> pending=new ArrayList<>();
        for(int i=0;i<old.rows.length();i++){
            JSONObject row=old.rows.getJSONObject(i);
            String url=row.getString("url");
            if(!urls.contains(url))pending.add(row);
            else if(!pending.isEmpty()){before.put(url,pending);pending=new ArrayList<>();}
        }
        if(before.isEmpty()&&pending.isEmpty())return fresh;
        JSONArray out=new JSONArray();
        for(int i=0;i<fresh.length();i++){
            JSONObject row=fresh.getJSONObject(i);
            List<JSONObject> previous=before.get(row.getString("url"));
            if(previous!=null)for(JSONObject item:previous)out.put(item);
            out.put(row);
        }
        for(JSONObject row:pending)out.put(row);
        if(out.length()>10000)throw new Source.Invalid("合并旧目录后超过一万条，已保留原目录");
        return out;
    }
}
