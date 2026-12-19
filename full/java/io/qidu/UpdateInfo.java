// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;


import java.util.regex.*;
import org.json.*;

final class UpdateInfo {
    final String tag,url,version;
    String download;
    final int major,minor,patch,preview;
    final boolean prerelease;
    private UpdateInfo(String t,int a,int b,int c,int p,boolean pre){this(t,a,b,c,p,pre,t.startsWith("v")?t.substring(1):t);}
    private UpdateInfo(String t,int a,int b,int c,int p,boolean pre,String display){
        tag=t;major=a;minor=b;patch=c;preview=p;prerelease=pre;version=display;
        url="https://github.com/George01230123/QiduReader-Android/releases/tag/"+t;
    }
    static UpdateInfo parse(String tag,boolean pre){
        Matcher m=Pattern.compile("^v?(\\d+)\\.(\\d+)\\.(\\d+)(?:-preview(\\d+))?$").matcher(tag);
        if(!m.matches())return null;
        boolean suffix=m.group(4)!=null;
        if(suffix!=pre)return null;
        try{return new UpdateInfo(tag,Integer.parseInt(m.group(1)),Integer.parseInt(m.group(2)),Integer.parseInt(m.group(3)),suffix?Integer.parseInt(m.group(4)):0,pre);}
        catch(NumberFormatException e){return null;}
    }
    int compare(UpdateInfo b){
        int c=Integer.compare(major,b.major);if(c!=0)return c;
        c=Integer.compare(minor,b.minor);if(c!=0)return c;
        c=Integer.compare(patch,b.patch);if(c!=0)return c;
        if(prerelease!=b.prerelease)return prerelease?-1:1;
        return Integer.compare(preview,b.preview);
    }
    static UpdateInfo best(JSONArray releases,String current,boolean full){
        UpdateInfo local=parse(current,false);
        if(local==null)local=parse(current,true);
        if(local==null)return null;
        UpdateInfo best=null;
        String assetName=full?"QiduReader-Full-":"QiduReader-Lite-";
        for(int i=0;i<releases.length();i++){
            JSONObject release=releases.optJSONObject(i);if(release==null||release.optBoolean("draft",true))continue;
            String tag=release.optString("tag_name");
            if(parse(tag,release.optBoolean("prerelease",false))==null)continue;
            if(!full&&release.optBoolean("prerelease",false))continue;
            // A shared release may contain two independently versioned APKs.
            JSONArray assets=release.optJSONArray("assets");
            if(assets==null)continue;
            for(int n=0;n<assets.length();n++){
                JSONObject item=assets.optJSONObject(n);
                if(item==null)continue;
                String file=item.optString("name");
                if(!file.startsWith(assetName)||!file.endsWith(".apk"))continue;
                String v=file.substring(assetName.length(),file.length()-4);
                UpdateInfo candidate=parse(v,v.contains("-preview"));
                if(candidate==null||!v.equals(candidate.version)||(!full&&candidate.prerelease))continue;
                if(candidate.compare(local)<=0||(best!=null&&candidate.compare(best)<=0))continue;
                best=new UpdateInfo(tag,candidate.major,candidate.minor,candidate.patch,candidate.preview,candidate.prerelease,v);
                best.download="https://github.com/George01230123/QiduReader-Android/releases/download/"+tag+"/"+file;
            }
        }
        return best;
    }
}