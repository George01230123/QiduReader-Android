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
    private JsonRules(){}
    static void validate(String path)throws Source.Invalid{
        if(path.length()>160||!path.startsWith("$"))throw new Source.Invalid("JSONPath 规则无效");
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
        List<Object> values=new ArrayList<>();if(data!=null)values.add(data);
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
    static Elements all(Element root,String path){Elements out=new Elements();for(Object value:evaluate(root,path))out.add(new JsonElement(value));return out;}
    static String scalar(Object value){return value instanceof String||value instanceof Number||value instanceof Boolean?value.toString().trim():"";}
    static String value(Element root,String path){
        List<Object> values=evaluate(root,path);if(values.isEmpty())return "";Object value=values.get(0);
        return scalar(value);
    }
}
