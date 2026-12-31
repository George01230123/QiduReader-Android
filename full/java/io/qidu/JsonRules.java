// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.util.*;
import java.util.regex.*;
import org.json.*;
import org.jsoup.nodes.*;
import org.jsoup.select.Elements;

/** Bounded JSONPath subset: named fields, numeric indexes and at most two array wildcards. */
final class JsonRules {
    private static final Pattern TOKEN=Pattern.compile("\\.([A-Za-z_][A-Za-z0-9_-]*)|\\[([0-9]{1,4}|\\*)\\]");
    private static final Pattern NESTED_ARRAY=Pattern.compile("^\\$\\.\\.([A-Za-z_][A-Za-z0-9_-]{0,62})\\[\\*\\]$");
    private static final Pattern NESTED_FIELD=Pattern.compile("^\\$\\.\\.(content|chapterContent|title|author|imgUrl|id|bookId|chapterId|bookName|chapterName)$");
    private static final Pattern NESTED_LIST=Pattern.compile("^\\$\\.\\.([A-Za-z_][A-Za-z0-9_-]{0,62})(\\.[A-Za-z_][A-Za-z0-9_-]{0,62}(?:\\.[A-Za-z_][A-Za-z0-9_-]{0,62}){0,3})\\[\\*\\]$");
    private static final Pattern SLOT=Pattern.compile("\\{\\{(\\$\\.\\.?[A-Za-z_][A-Za-z0-9_.-]*)\\}\\}|\\{(\\$\\.\\.?[A-Za-z_][A-Za-z0-9_.-]*)\\}");
    private JsonRules(){}
    static boolean template(String value){
        return (value.startsWith("/")||value.startsWith("https://")||value.startsWith("http://"))&&value.contains("{$.");
    }
    static void validateTemplate(String value)throws Source.Invalid{
        String literal=SLOT.matcher(value).replaceAll("");
        if(literal.matches("(?s).*[{}\\s\\\\].*")||literal.contains("@js")||literal.contains(",{")||value.length()>512)
            throw new Source.Invalid("JSON 链接模板仅支持静态路径和字段");
        Matcher m=SLOT.matcher(value);int count=0;
        while(m.find()){
            String path=m.group(1)!=null?m.group(1):m.group(2);
            if(++count>6)throw new Source.Invalid("JSON 链接字段过多");
            validate(path);
        }
        if(count==0)throw new Source.Invalid("无效 JSON 链接字段");
    }
    static String render(Element row,String template){
        Matcher m=SLOT.matcher(template);StringBuffer out=new StringBuffer();
        while(m.find()){
            String path=m.group(1)!=null?m.group(1):m.group(2);
            String v=value(row,path);
            if(v.isEmpty()||v.length()>512||v.equals(".")||v.equals(".."))return "";
            try{m.appendReplacement(out,Matcher.quoteReplacement(java.net.URLEncoder.encode(v,"UTF-8").replace("+","%20")));}
            catch(java.io.UnsupportedEncodingException impossible){throw new AssertionError(impossible);}
        }
        return m.appendTail(out).toString();
    }
    private static void collect(Object node,String key,String[] fields,List<Object> out,int[] remaining){
        if(remaining[0]--<=0||out.size()>10000)return;
        if(node instanceof JSONObject){
            JSONObject obj=(JSONObject)node;
            for(Iterator<String> it=obj.keys();it.hasNext()&&remaining[0]>0&&out.size()<=10000;){
                String field=it.next();Object item=obj.opt(field);
                if(key.equals(field)){
                    Object found=item;
                    for(String name:fields)found=found instanceof JSONObject?((JSONObject)found).opt(name):null;
                    if(!(found instanceof JSONArray)){
                        if(fields.length==0&&!scalar(found).isEmpty())out.add(found);
                        continue;
                    }
                    JSONArray list=(JSONArray)found;
                    for(int i=0;i<list.length()&&out.size()<=10000;i++)out.add(list.opt(i));
                }else collect(item,key,fields,out,remaining);
            }
        }else if(node instanceof JSONArray){
            JSONArray list=(JSONArray)node;
            for(int i=0;i<list.length()&&remaining[0]>0&&out.size()<=10000;i++)collect(list.opt(i),key,fields,out,remaining);
        }
    }
    static void validate(String path)throws Source.Invalid{
        if(path.length()>160||!path.startsWith("$"))throw new Source.Invalid("JSONPath 规则无效");
        if(NESTED_ARRAY.matcher(path).matches()||NESTED_FIELD.matcher(path).matches()||NESTED_LIST.matcher(path).matches())return;
        Matcher matcher=TOKEN.matcher(path);int end=1,count=0,wildcards=0;
        while(matcher.find()){
            if(matcher.start()!=end||++count>16||"*".equals(matcher.group(2))&&++wildcards>2)throw new Source.Invalid("不支持此 JSONPath 规则");
            end=matcher.end();
        }
        if(end!=path.length())throw new Source.Invalid("仅支持 JSONPath 字段、数组下标和有限通配符");
    }
    static final class JsonDocument extends Document {
        final Object data;JsonDocument(Object data){super("");this.data=data;}
    }
    static final class JsonElement extends Element {
        final Object data;JsonElement(Object data){super("qidu-json");this.data=data;}
    }
    static Document document(String raw)throws Source.Invalid{
        int depth=0;boolean quoted=false,escape=false;
        for(int i=0;i<raw.length();i++){
            char c=raw.charAt(i);
            if(quoted){if(escape)escape=false;else if(c=='\\')escape=true;else if(c=='"')quoted=false;continue;}
            if(c=='"')quoted=true;
            else if(c=='{'||c=='['){if(++depth>32)throw new Source.Invalid("JSON 页面嵌套过深");}
            else if(c=='}'||c==']'){if(--depth<0)throw new Source.Invalid("JSON 页面格式错误");}
        }
        if(depth!=0||quoted)throw new Source.Invalid("JSON 页面格式错误或内容不完整");
        try{
            JSONTokener tokener=new JSONTokener(raw);Object data=tokener.nextValue();
            if(!(data instanceof JSONObject||data instanceof JSONArray)||tokener.nextClean()!=0)throw new JSONException("invalid");
            return new JsonDocument(data);
        }catch(JSONException e){throw new Source.Invalid("JSON 页面格式错误");}
    }
    static List<Object> evaluate(Element root,String path){
        Object data=root instanceof JsonDocument?((JsonDocument)root).data:root instanceof JsonElement?((JsonElement)root).data:null;
        List<Object> values=new ArrayList<>();
        Matcher nested=NESTED_ARRAY.matcher(path);
        Matcher single=NESTED_FIELD.matcher(path),list=NESTED_LIST.matcher(path);
        if(nested.matches()||single.matches()||list.matches()){
            int[] remaining={50000};
            String key=nested.matches()?nested.group(1):single.matches()?single.group(1):list.group(1);
            String[] fields=list.matches()?list.group(2).substring(1).split("\\."):new String[0];
            collect(data,key,fields,values,remaining);
            if(remaining[0]<=0)values.clear();
            return values;
        }
        if(data!=null)values.add(data);
        Matcher matcher=TOKEN.matcher(path);
        while(matcher.find()){
            List<Object> next=new ArrayList<>();
            for(Object item:values){
                if(matcher.group(1)!=null&&item instanceof JSONObject){Object value=((JSONObject)item).opt(matcher.group(1));if(value!=null&&value!=JSONObject.NULL)next.add(value);}
                else if(matcher.group(2)!=null&&item instanceof JSONArray){
                    JSONArray array=(JSONArray)item;String index=matcher.group(2);
                    if(index.equals("*")){for(int i=0;i<Math.min(10001,array.length())&&next.size()<10001;i++)next.add(array.opt(i));}
                    else{Object value=array.opt(Integer.parseInt(index));if(value!=null&&value!=JSONObject.NULL)next.add(value);}
                }
                if(next.size()>10000)break;
            }
            values=next;
        }
        return values;
    }
    static Elements all(Element root,String path){
        Elements out=new Elements();
        for(Object value:evaluate(root,path)){
            if(value instanceof JSONArray){
                JSONArray items=(JSONArray)value;
                for(int i=0;i<items.length()&&out.size()<10001;i++)out.add(new JsonElement(items.opt(i)));
            }else out.add(new JsonElement(value));
            if(out.size()>=10001)break;
        }
        return out;
    }
    static String scalar(Object value){return value instanceof String||value instanceof Number||value instanceof Boolean?value.toString().trim():"";}
    static String paragraphs(Element root,String path)throws Source.Invalid{
        List<Object> values=evaluate(root,path);
        if(values.size()>10000)throw new Source.Invalid("正文段落过多");
        if(NESTED_FIELD.matcher(path).matches()&&values.size()>1)throw new Source.Invalid("存在多个同名正文字段，请指定准确路径");
        StringBuilder text=new StringBuilder();
        for(Object value:values){
            if(value instanceof JSONArray){
                JSONArray items=(JSONArray)value;
                if(items.length()>10000)throw new Source.Invalid("正文段落过多");
                for(int i=0;i<items.length();i++)append(text,items.opt(i));
            }else append(text,value);
        }
        return text.toString();
    }
    private static void append(StringBuilder out,Object value)throws Source.Invalid{
        if(value==null||value==JSONObject.NULL)return;
        if(!(value instanceof String))throw new Source.Invalid("JSON 正文段落必须是文本");
        String line=scalar(value);if(line.isEmpty())return;
        if(out.length()>0)out.append('\n');
        if(out.length()+line.length()>160000)throw new Source.Invalid("单章正文超过长度限制");
        out.append(line);
    }
    static String value(Element root,String path){
        List<Object> values=evaluate(root,path);if(values.isEmpty()||values.size()!=1&&NESTED_FIELD.matcher(path).matches())return "";Object value=values.get(0);
        return scalar(value);
    }
}
