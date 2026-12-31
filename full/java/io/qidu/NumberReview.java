// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.util.*;
import org.json.*;
import io.qidu.Library.Catalog;

/** Local editorial decisions are scoped to this catalog, never to a source rule. */
final class NumberReview {
    final Map<Integer,String> changes=new LinkedHashMap<>();
    final List<String> preview=new ArrayList<>();
    boolean saved;
    static CharSequence heading(CharSequence raw,String original,String corrected){
        int end=android.text.TextUtils.indexOf(raw,'\n');
        if(end<0)end=raw.length();
        String first=raw.subSequence(0,end).toString();
        if(!first.trim().equals(original))return raw;
        int offset=first.indexOf(original);
        return new android.text.SpannableStringBuilder(raw).replace(offset,offset+original.length(),corrected);
    }
    static String numeral(int n){
        if(n<=0||n>999)return Integer.toString(n);
        String digits="零一二三四五六七八九",s="";
        if(n>=100)s+=digits.charAt(n/100)+"百";
        if(n/10%10!=0){
            if(n>=20)s+=digits.charAt(n/10%10);
            s+="十";
        }else if(n>100&&n%10!=0)s+="零";
        if(n%10!=0)s+=digits.charAt(n%10);
        return s;
    }
    void inspect(Catalog book,Set<Integer> verified)throws Exception{
        int ordinal=0;
        for(int i=0;i<book.ids.size();i++){
            JSONObject row=book.rows.getJSONObject(i);
            if(row.has("numberOriginal")||row.has("checkedJump"))saved=true;
            String title=book.name(i);
            int n=TocAudit.number(title);
            if(n<=0)continue;
            ordinal++;
            if(i==0||i+1>=book.ids.size()||row.has("originalName")||row.has("checkedJump")
                ||!verified.contains(i-1)||!verified.contains(i)||!verified.contains(i+1))continue;
            int before=TocAudit.number(book.name(i-1)),after=TocAudit.number(book.name(i+1));
            if(before<1||n<=before+1||!TocAudit.volume(title).isEmpty()
                ||!TocAudit.volume(book.name(i-1)).isEmpty()||!TocAudit.volume(book.name(i+1)).isEmpty())continue;
            String fixed="";
            if(after==before+2&&n>after&&n-before<=12&&i+n-before-1<book.ids.size()){
                boolean sequence=true;
                for(int k=2;k<=n-before;k++){
                    int p=i+k-1;
                    if(!verified.contains(p)||TocAudit.number(book.name(p))!=before+k)sequence=false;
                }
                if(!sequence||!title.matches("^第"+TocAudit.DIGITS+"[章节回].*"))continue;
                fixed=title.replaceFirst("^第"+TocAudit.DIGITS,"第"+numeral(before+1));
            }else if(n!=before+2||after!=n+1)continue;
            changes.put(i,fixed);
            preview.add("目录 "+(i+1)+" · 正文 "+ordinal+" · "+title+"\n"+before+" → "+n+" → "+after+
                (fixed.isEmpty()?"　保留跳号":"　改为 "+(before+1)));
        }
    }
    void apply(JSONArray rows,boolean undo)throws Exception{
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i);
            if(undo){
                row.remove("checkedJump");
                if(row.has("numberOriginal")){
                    row.put("name",row.getString("numberOriginal"));
                    row.remove("numberOriginal");row.remove("originalName");
                }
            }else if(changes.containsKey(i)){
                String fixed=changes.get(i);
                if(fixed.isEmpty())row.put("checkedJump",TocAudit.neighbors(rows.getJSONObject(i-1),row,rows.getJSONObject(i+1)));
                else row.put("numberOriginal",row.getString("name")).put("originalName",row.getString("name")).put("name",fixed);
            }
        }
    }
}
