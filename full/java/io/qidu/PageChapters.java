// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.util.regex.*;
import org.jsoup.nodes.Document;
import org.json.*;

/** Legado books whose "chapters" are numbered HTML pages. */
final class PageChapters {
    static int compile(JSONObject toc){
        if(!"text".equals(toc.optString("chapterName"))||!"href".equals(toc.optString("chapterUrl")))return 0;
        String raw=toc.optString("chapterList");
        if(raw.length()>2048||!raw.startsWith("@js:"))return 0;
        String script=raw.substring(4).replaceAll("\\s+","");
        if(script.equals("page=result.match(/<b>(\\d*)<\\/b>\\/<b>(\\d+)<\\/b>/)[2];//java.log(page)list=[];list.push({text:'第1页',href:baseUrl});if(page>=2){for(vari=2;i<=page;i++){href1=baseUrl.replace(/.html/,'')+'_'+i+'.html';list.push({text:'第'+i+'页',href:href1});}}list"))return 2;
        if(script.equals("varpage=src.match(/<b>(\\d+)<.b>/)[1];varurl=baseUrl.replace(/.html/,\"_0.html\")varlist=[{text:\"第1章\",href:baseUrl}];if(page&&list){for(i=1;i<page;i++){list.push({text:`第${i+1}章`,href:url.replace(/_0/,\"_\"+i)})}list;}else{java.longToast(\"目录获取失败，检查网络或稍后再试！\")}"))return 1;
        return 0;
    }
    static JSONArray rows(int kind,String address,Document doc,int advertised)throws Exception{
        if(!address.endsWith(".html"))throw invalid();
        Pattern p=Pattern.compile(kind==2?"<b>\\s*1\\s*</b>\\s*/\\s*<b>\\s*(\\d+)\\s*</b>":"<b>\\s*(\\d+)\\s*</b>");
        Matcher m=p.matcher(doc.html());
        int count=0;
        while(m.find()){
            if(m.group(1).length()>4)throw invalid();
            int n=Integer.parseInt(m.group(1));
            if(n<1||n>5000||count!=0&&count!=n)throw invalid();
            count=n;
        }
        if(count==0||advertised>count)throw invalid();
        String root=address.substring(0,address.length()-5);
        JSONArray result=new JSONArray();
        for(int i=1;i<=count;i++){
            String url=i==1?address:root+"_"+(kind==1?i-1:i)+".html";
            if(url.length()>4096||(long)i*(url.length()+16)>2097152)throw invalid();
            result.put(new JSONObject().put("name","第"+i+(kind==1?"章":"页")).put("url",url));
        }
        return result;
    }
    private static Source.Invalid invalid(){return new Source.Invalid("分页目录页数缺失、矛盾或过大");}
}
