// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.util.*;
import org.json.*;

/** Translate old declarative forms once, before compiling a rule. No script evaluation. */
final class RuleCompat {
    static String secure(String raw){
        String s=raw.trim();
        if(s.startsWith("//"))return "https:"+s;
        if(!s.regionMatches(true,0,"http://",0,7))return s;
        return s.replaceFirst("(?i)^http://([a-z0-9.-]+):80(?=[/?#]|$)","https://$1")
            .replaceFirst("(?i)^http://","https://");
    }
    static String search(String raw){
        raw=raw.trim().replace("{{page-1}}","0")
            .replace("{{encodeURIComponent(key)}}","{{key}}")
            .replace("{{java.encodeURI(key)}}","{{key}}")
            .replaceFirst("(?s),<\\s*([\"']charset[\"']\\s*:\\s*[\"'][a-zA-Z0-9_-]+[\"'])\\s*>$",",{$1}");
        return secure(raw).replaceAll("<,([?&][a-zA-Z0-9_-]+=\\{\\{page(?:\\+1)?\\}\\})>","")
            .replace("{{page+1}}","2").replace("{{ key }}","{{key}}").replace("{{ page }}","{{page}}")
            .replaceAll("(?<=[=/])searchKey(?=[&/},]|$)","{{key}}").replaceAll("(?<=[=/])searchPage(?=[&/},]|$)","{{page}}");
    }
    static boolean emptyLogin(String raw){
        return raw.trim().isEmpty()||raw.matches("\\s*\\{\\s*\"url\"\\s*:\\s*\"(?:null)?\"\\s*\\}\\s*");
    }
    static JSONObject rules(JSONObject input)throws Exception{
        boolean needsTranslation=input.has("ruleSearchList")||input.has("ruleSearchUrl")||input.has("httpUserAgent");
        for(String k:new String[]{"ruleSearch","ruleBookInfo","ruleToc","ruleContent"})
            if(input.opt(k) instanceof String)needsTranslation=true;
        JSONObject details=input.optJSONObject("ruleBookInfo");
        if(details!=null&&details.optString("init","").trim().startsWith("@put:"))needsTranslation=true;
        if(!needsTranslation)return input;
        JSONObject obj=new JSONObject(input.toString());
        String[][] groups={
            {"ruleSearch","bookList:ruleSearchList","name:ruleSearchName","author:ruleSearchAuthor","bookUrl:ruleSearchNoteUrl","coverUrl:ruleSearchCoverUrl"},
            {"ruleBookInfo","name:ruleBookName","tocUrl:ruleChapterUrl","author:ruleBookAuthor","intro:ruleIntroduce"},
            {"ruleToc","chapterList:ruleChapterList","chapterName:ruleChapterName","chapterUrl:ruleContentUrl","nextTocUrl:ruleChapterUrlNext"},
            {"ruleContent","content:ruleBookContent","nextContentUrl:ruleContentUrlNext"}};
        boolean legacy=obj.has("ruleSearchList");
        for(String[] group:groups){
            String key=group[0];JSONObject part=obj.optJSONObject(key);
            if(part==null&&obj.optString(key,"").trim().startsWith("{"))part=new JSONObject(obj.getString(key));
            if(part==null&&!legacy)continue;
            if(part==null)part=new JSONObject();
            for(int i=1;i<group.length;i++){
                String[] pair=group[i].split(":");
                if(!part.has(pair[0])&&obj.has(pair[1]))part.put(pair[0],obj.get(pair[1]));
            }
            obj.put(key,part);
        }
        if(!obj.has("searchUrl")&&obj.has("ruleSearchUrl"))obj.put("searchUrl",obj.get("ruleSearchUrl"));
        if(!obj.has("header")&&!obj.optString("httpUserAgent","").isEmpty())
            obj.put("header",new JSONObject().put("User-Agent",obj.getString("httpUserAgent")));
        details=obj.optJSONObject("ruleBookInfo");
        if(details!=null){
            String init=details.optString("init","").trim();
            if(init.startsWith("@put:{")&&init.endsWith("}")&&init.length()<=4096&&init.indexOf('{',6)<0){
                try{
                    JSONObject bindings=new JSONObject(init.substring(5));
                    for(String field:new String[]{"name","author","coverUrl","intro","kind","lastChapter","tocUrl"}){
                        String ref=details.optString(field,"").trim();
                        if(!ref.matches("@get:\\{[a-zA-Z0-9_]{1,32}\\}"))continue;
                        Object selector=bindings.opt(ref.substring(6,ref.length()-1));
                        if(selector instanceof String&&!((String)selector).trim().isEmpty())details.put(field,selector);
                    }
                }catch(JSONException ignored){ /* Unresolved required references fail in rule compilation. */ }
            }
        }
        return obj;
    }
    static String selector(String value)throws Source.Invalid{
        String v=value.trim().replaceFirst("(?i)^@css:","").replaceFirst("(?i)^@xpath:","");
        v=v.replaceFirst("(?i)^@json:","");
        if(v.startsWith("{{$.")&&v.endsWith("}}"))v=v.substring(2,v.length()-2);
        if(v.endsWith(".*")&&v.startsWith("$"))v=v.substring(0,v.length()-2)+"[*]";
        if(v.startsWith("$"))return v.replace(".[*]","[*]").replaceAll("\\[['\"]([A-Za-z_][A-Za-z0-9_-]*)['\"]\\]",".$1");
        if(v.equals("/text()")||v.equals("text()"))return "text";
        if(v.startsWith("./")||v.startsWith("/")){
            v=v.replaceAll("contains\\(\\s*@class\\s*,\\s*['\"]([\\w-]+)['\"]\\s*\\)","@class*=$1");
            v=v.replaceAll("\\[not\\(@selected\\)\\]","");
            v=v.replaceFirst("^\\.","").replaceFirst("^//?","");
            v=v.replaceFirst("//?text\\(\\)$","@text").replaceFirst("//?@([a-zA-Z0-9_-]+)$","@$1");
            v=v.replace("[@","[");
            if(v.matches(".*\\[position\\(\\)\\s*>[=]?\\s*[0-9]{1,4}\\].*")||
                v.matches(".*\\[[0-9]{1,4}\\].*")){
                if(v.contains("..")||v.contains("::")&&!v.contains("/following-sibling::"))
                    throw new Source.Invalid("不支持此 XPath 选择器");
                java.util.regex.Matcher m=java.util.regex.Pattern.compile("\\[(?:position\\(\\)\\s*(>=|>)\\s*)?([0-9]{1,4})\\]").matcher(v);
                StringBuffer buf=new StringBuffer();
                while(m.find()){
                    int n=Integer.parseInt(m.group(2));
                    if(n<1)throw new Source.Invalid("XPath 位置必须大于零");
                    String idx=m.group(1)==null?String.valueOf(n):"n+"+(n+(">".equals(m.group(1))?1:0));
                    m.appendReplacement(buf,":nth-of-type("+idx+")");
                }
                m.appendTail(buf);
                v=buf.toString().replace("/following-sibling::"," ~ ");
            }
            v=v.replaceAll("\\[text\\(\\)\\s*=\\s*['\"]([\\p{L}0-9 ]{1,32})['\"]\\]",":containsOwn($1)")
                .replaceAll("\\[contains\\(text\\(\\),\\s*['\"]([\\p{L}0-9 ]{1,32})['\"]\\)\\]",":containsOwn($1)");
            v=v.replaceAll(" and text\\(\\)\\s*=\\s*['\"]([\\p{L}0-9 ]{1,32})['\"]\\]","]:containsOwn($1)");
            if(v.contains("..")||v.contains("::")||plainCss(v).contains("(")||v.matches(".*\\[[0-9]+\\].*"))
                throw new Source.Invalid("不支持此 XPath 选择器");
            v=v.replace("//"," ").replace("/"," > ");
        }
        return v.replaceFirst("(?i)@textNode$","@textNodes").replaceAll("\\.!(?=-?[0-9])","!");
    }
    static String plainCss(String value){
        return value.replaceAll(":(?:nth-child|nth-of-type)\\((?:n\\+)?[1-9][0-9]{0,3}\\)","")
            .replaceAll(":(?:first-child|last-child|first-of-type|last-of-type)(?![-a-zA-Z])","")
            .replaceAll(":containsOwn\\([\\p{L}0-9 ]{1,32}\\)","");
    }
    static final class Cleanup {
        final com.google.re2j.Pattern pattern;
        final String replacement;
        final boolean first;
        static void checkGroups(String replacement,com.google.re2j.Pattern pattern)throws Source.Invalid{
            int groups=pattern.matcher("").groupCount();
            for(int i=0;i<replacement.length();i++)if(replacement.charAt(i)=='$'){
                if(++i>=replacement.length()||replacement.charAt(i)<'1'||replacement.charAt(i)>'9'
                    ||replacement.charAt(i)-'0'>groups||i+1<replacement.length()&&Character.isDigit(replacement.charAt(i+1)))throw invalid();
            }
        }
        static void append(StringBuilder out,String replacement,com.google.re2j.Matcher match){
            for(int i=0;i<replacement.length();i++){
                char c=replacement.charAt(i);
                if(c!='$')out.append(c);
                else{
                    String v=match.group(replacement.charAt(++i)-'0');
                    if(v!=null)out.append(v);
                    if(out.length()>160000)return;
                }
            }
        }
        Cleanup(String spec)throws Source.Invalid{
            first=spec.endsWith("###");
            if(first)spec=spec.substring(0,spec.length()-3);
            String[] parts=spec.split("##",-1);
            if(parts.length>2||parts[0].isEmpty()||spec.length()>512)throw invalid();
            replacement=parts.length==2?parts[1]:"";
            if(replacement.length()>32||replacement.matches("(?s).*[\\\\{}].*")||spec.contains("@js")||spec.contains("<js>"))throw invalid();
            String expr=parts[0].replaceAll("\\\\(?=[^\\x00-\\x7f]|[_>])","");
            String checked=expr.replaceAll("\\[\\\\s\\\\S\\]\\{(?:[1-9]|1[0-6])\\}","");
            if(checked.contains("{")||checked.contains("}")||expr.matches("(?s).*\\)[+*].*")
                ||expr.chars().filter(c->c=='(').count()>12)throw invalid();
            try{
                pattern=com.google.re2j.Pattern.compile(expr);
                checkGroups(replacement,pattern);
                if(pattern.matcher("").find())throw invalid();
            }catch(IllegalArgumentException|com.google.re2j.PatternSyntaxException e){throw invalid();}
        }
        static Source.Invalid invalid(){return new Source.Invalid("不支持此文本清理表达式，请使用固定文字或简单 RE2 规则");}
        String apply(String text){
            if(text.length()>160000)return "";
            com.google.re2j.Matcher m=pattern.matcher(text);
            StringBuilder out=new StringBuilder();int start=0;
            while(m.find()){
                if(!first)out.append(text,start,m.start());
                append(out,replacement,m);
                if(first)return out.length()>160000?"":out.toString().trim();
                if(out.length()>160000)return "";
                start=m.end();
            }
            return first||out.length()+text.length()-start>160000?"":out.append(text,start,text.length()).toString().trim();
        }
    }
}
