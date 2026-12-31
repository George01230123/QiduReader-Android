// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.util.*;
import java.util.regex.*;
import org.jsoup.nodes.*;

/** Two common Legado loops expressed as a finite, pre-validated list of same-site URLs. */
final class CatalogPlan {
    private final Source.Rule anchor;
    private CatalogPlan(Source.Rule anchor){this.anchor=anchor;}
    static CatalogPlan compile(String raw)throws Source.Invalid{
        int pos=raw.indexOf("@js:");
        if(pos<0)return null;
        String code=raw.substring(pos+4).replaceAll("\\s+","");
        if(pos>0&&code.equals("next=[];url=result[0];length=result.length;p=src.match(/page-link\">1\\/(\\d+)/)||[];page=Number(p[1]);if(length<page){for(i=2;i<=page;i++){link=String(url).replace(/_\\d+/,`_${i}`);next.push(link)}next;}elseresult")){
            Source.Rule link=new Source.Rule(raw.substring(0,pos).trim(),"href");
            if(!"href".equals(link.extract))throw RuleExpression.invalid();
            return new CatalogPlan(link);
        }
        if(pos==0&&code.equals("if(result.match(/\\/(\\d+)页/)){varn=result.match(/\\/(\\d+)页/)[1];baseUrl=baseUrl.replace(/(.+)\\//,'$1');varlist=[];for(vari=2;i<=n;i++){list.push(baseUrl+\"_\"+i+\"/\");}list}"))
            return new CatalogPlan(null);
        return null;
    }
    Queue<String> links(Source source,String address,Document doc)throws Source.Invalid{
        boolean numbered=anchor!=null;
        String text=numbered?doc.select(".page-link").text():doc.text();
        Matcher m=Pattern.compile(numbered?"(?<!\\d)1\\s*/\\s*(\\d+)":"页?\\s*/\\s*(\\d+)页").matcher(text);
        int count=0;
        while(m.find()){
            if(m.group(1).length()>3)throw invalid();
            int n=Integer.parseInt(m.group(1));
            if(n<1||n>100||count!=0&&count!=n)throw invalid();
            count=n;
        }
        Queue<String> results=new ArrayDeque<>();
        if(count==0){
            if(!doc.select(".page-link a[href],a[rel=next],a:matchesOwn(下一页|下页|下一頁)").isEmpty())throw invalid();
            return results;
        }
        if(count==1)return results;
        String template=numbered?anchor.value(doc,true):address;
        if(numbered&&!template.matches(".*_[0-9]+(?:\\.html?|/)?")||!numbered&&!address.endsWith("/"))throw invalid();
        Set<String> seen=new HashSet<>();seen.add(address);
        for(int i=2;i<=count;i++){
            String target=numbered?template.replaceFirst("_[0-9]+(?=(?:\\.html?|/)?$)","_"+i):address.substring(0,address.length()-1)+"_"+i+"/";
            String resolved=source.resolve(address,target);
            if(!seen.add(resolved))throw invalid();
            results.add(resolved);
        }
        return results;
    }
    private static Source.Invalid invalid(){return new Source.Invalid("目录分页总数或地址不明确，无法确认完整顺序");}
}
