// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.util.*;
import java.util.regex.*;
import okhttp3.HttpUrl;
import org.jsoup.nodes.*;
import org.json.JSONObject;

/** Compile supported Legado preflight operations. Never invoke arbitrary host APIs. */
final class DynamicSearch {
    enum Mode { STATIC, REDIRECT, ACTION }
    final Mode mode;
    final boolean privateSession;
    final String template;
    final boolean namedForm,hiddenField;
    private static final Pattern POST=Pattern.compile(
        "(?:burl=source\\.getKey\\(\\)\\.match\\(/\\(\\[\\^#\\]\\*\\)/\\)\\[1\\];)?url=(?:burl\\+)?\"([^\"\\\\]{1,256})\";body=\"(searchkey=|searchtype=all&searchkey=)\"\\+key;head=\\{\"referer\":(?:burl|\"[^\"]{1,256}\")\\};\\$=java\\.post\\(url,body,head\\)\\.headers\\(\\);(uri|url)=\\$\\.Location\\|\\|\\$\\.location;String\\(\\3\\)\\.replace\\('1\\.html','\\{\\{page\\}\\}\\.html'\\);?");
    private static String post(String path,String body)throws Source.Invalid{
        if(!path.matches("(?:https?://[A-Za-z0-9.-]+)?/[a-zA-Z0-9_./-]*"))throw unsupported();
        return path+",{\"method\":\"POST\",\"body\":\""+body+"\"}";
    }
    private static String script(String code)throws Source.Invalid{
        String compact=code.replaceAll("\\s+","").replace("page}\\}","page}}");
        Matcher post=POST.matcher(compact);
        if(post.matches())return post(post.group(1),post.group(2)+"{{key}}");
        if(compact.equals("varurl=source.getKey();varhtml=java.ajax(url);so=org.jsoup.Jsoup.parse(html).select('form[name=t_frmsearch]').attr('action');cookie.removeCookie(url)url+so+\",\"+JSON.stringify({\"body\":\"searchkey={{key}}&searchtype=all\",\"method\":\"post\"})"))
            return "named";
        if(compact.equals("varurl=source.getKey();varhtml=java.ajax(url);token=org.jsoup.Jsoup.parse(html).select('input[name=_token]').attr('value');url+\"/search,\"+JSON.stringify({\"body\":`_token=${token}&keyword=${key}&searchtype=articlename`,\"method\":\"post\"})"))
            return "hidden";
        if(compact.equals("burl=source.getKey().match(/([^#]*)/)[1];url=burl+\"/e/search/\";body=\"show=title%2Cnewstext&keyboard=\"+key;$=java.post(url+\"index.php\",body,{}).headers();uri=$.Location||$.location;url+=String(uri).replace('?','<?,index.php?page={{page-1}}&>');"))
            return post("/e/search/index.php","show=title%2Cnewstext&keyboard={{key}}");
        if(compact.equals("(()=>{if(page==1){leturl=source.getKey()+'/e/search/index.php,'+JSON.stringify({\"method\":\"POST\",\"body\":`keyboard=${key}&show=title&tempid=1&tbname=article`});returnjava.put('surl',String(java.connect(url).raw().request().url()));}else{returnjava.get('surl').replace(/result.+searchid/,`result/index.php?page=${page-1}&searchid`);}})()"))
            return post("/e/search/index.php","keyboard={{key}}&show=title&tempid=1&tbname=article");
        return null;
    }
    private static final Pattern ACTION=Pattern.compile("java\\.ajax\\((?:url|source\\.getKey\\(\\))\\)\\.match\\(/(?:form|search)\\.\\*\\??action=([\"'])\\(\\.[+*]\\?\\)\\1/i?\\)\\[1\\];?");
    private static final Pattern UA=Pattern.compile("<js>\\(\\(\\)=>\\{(?:var|let|const)ua=\"([^\"\\\\]{1,512})\";(?:var|let|const)(\\w{1,32})=\\{\"User-Agent\":ua\\};returnJSON\\.stringify\\(\\2\\);?\\}\\)\\(\\);?</js>");
    static String header(String raw)throws Exception{
        if(raw.startsWith("Mozilla/")&&raw.length()<=512)return new JSONObject().put("User-Agent",raw).toString();
        if(raw.startsWith("@js:")&&raw.substring(4).trim().startsWith("JSON.stringify(")){
            String literal=raw.substring(4).trim().substring(15).trim();
            if(literal.endsWith(";"))literal=literal.substring(0,literal.length()-1).trim();
            if(!literal.startsWith("{")||!literal.endsWith("})"))throw unsupported();
            return literal.substring(0,literal.length()-1);
        }
        if(!raw.trim().startsWith("<js>"))return raw;
        int start=raw.indexOf('"'),end=raw.indexOf('"',start+1);
        if(start<0||end<=start||raw.length()>2048)throw unsupported();
        String compact=raw.substring(0,start).replaceAll("\\s+","")+raw.substring(start,end+1)+raw.substring(end+1).replaceAll("\\s+","");
        Matcher m=UA.matcher(compact);
        if(!m.matches())throw unsupported();
        return new JSONObject().put("User-Agent",m.group(1)).toString();
    }
    static Source.Invalid unsupported(){return new Source.Invalid("暂不支持此动态搜索脚本");}
    DynamicSearch(String raw)throws Source.Invalid{
        if(raw.length()>8192)throw unsupported();
        String value=raw.trim().replaceAll("\\{\\{\\s*\\(page\\s*-\\s*1\\)\\s*\\*\\s*[1-9][0-9]{0,3}\\s*\\}\\}","0");
        Mode kind=Mode.STATIC;boolean isolated=false;
        String compiled=value.startsWith("@js:")?script(value.substring(4)):null;
        namedForm="named".equals(compiled);hiddenField="hidden".equals(compiled);
        if(namedForm){
            kind=Mode.ACTION;isolated=true;
            value=post("/","searchkey={{key}}&searchtype=all").substring(1);
        }else if(hiddenField){
            kind=Mode.ACTION;isolated=true;
            value=post("/","keyword={{key}}&searchtype=articlename").substring(1);
        }else if(compiled!=null)value=compiled;
        if(value.startsWith("{{")&&value.contains("}}")){
            int end=value.indexOf("}}");
            String code=value.substring(2,end).replaceAll("\\s+","");
            String suffix=value.substring(end+2).trim();
            boolean bound=code.startsWith("url=source.getKey();");
            if(bound)code=code.substring("url=source.getKey();".length());
            if(!bound&&(code.contains("removeCookie(url)")||code.contains("ajax(url)")))throw unsupported();
            if(code.startsWith("cookie.removeCookie(url)")||code.startsWith("cookie.removeCookie(source.getKey())")){
                isolated=true;
                code=code.substring(code.startsWith("cookie.removeCookie(url)")?"cookie.removeCookie(url)".length():"cookie.removeCookie(source.getKey())".length());
                if(code.startsWith(";"))code=code.substring(1);
            }
            if(ACTION.matcher(code).matches()){
                kind=Mode.ACTION;
                if(!suffix.startsWith("?")&&!suffix.startsWith(","))throw unsupported();
                value=suffix;
            }else if(code.equals("java.connect(source.getKey()).raw().request().url()")){
                kind=Mode.REDIRECT;value=suffix;
                if(!suffix.matches("[a-zA-Z0-9_./?-].*")||suffix.startsWith("//"))throw unsupported();
            }else if(code.isEmpty()&&isolated)value=suffix;
            else if(code.equals("source.getVariable()?source.getVariable():source.getKey()")
                 ||code.equals("String(source.getVariable()!=\"\"?source.getVariable():source.getKey()).replace(/\\/$/,'')"))
                value="{{source.getKey()}}"+suffix;
            else if(isolated)throw unsupported();
        }
        mode=kind;privateSession=isolated;template=value;
    }
    okhttp3.FormBody fields(Document page,okhttp3.FormBody body)throws Source.Invalid{
        if(!hiddenField)return body;
        org.jsoup.select.Elements inputs=page.select("form[action] input[name=_token][value]");
        if(inputs.size()!=1||body==null)throw new Source.Invalid("搜索表单缺少唯一隐藏字段");
        String value=inputs.first().attr("value");
        if(value.isEmpty()||value.length()>512||value.matches("(?s).*\\p{Cc}.*"))throw new Source.Invalid("搜索表单隐藏字段无效");
        okhttp3.FormBody.Builder out=new okhttp3.FormBody.Builder().add("_token",value);
        for(int i=0;i<body.size();i++)out.addEncoded(body.encodedName(i),body.encodedValue(i));
        return out.build();
    }
    HttpUrl endpoint(HttpUrl base,Document page)throws Source.Invalid{
        HttpUrl landed=page.location().isEmpty()?base:Source.url(page.location(),base.host());
        if(mode==Mode.REDIRECT)return landed;
        Set<HttpUrl> candidates=new LinkedHashSet<>(),preferred=new LinkedHashSet<>();
        for(Element form:page.select(namedForm?"form[name=t_frmsearch][action]":"form[action]")){
            if(hiddenField&&form.selectFirst("input[name=_token][value]")==null)continue;
            if(form.selectFirst("input[type=password]")!=null)continue;
            String action=form.attr("action").trim();
            if(action.isEmpty()||action.startsWith("#"))continue;
            HttpUrl link=landed.resolve(RuleCompat.secure(action));
            if(link==null)continue;
            if(hiddenField&&!link.encodedPath().equals("/search"))continue;
            candidates.add(link);
            if(action.toLowerCase(Locale.ROOT).contains("search")||form.selectFirst("input[type=search],input[name=searchkey],input[name=q],input[name=keyword],input[name=keyboard]")!=null)
                preferred.add(link);
        }
        Set<HttpUrl> found=preferred.isEmpty()?candidates:preferred;
        if(found.size()!=1)throw new Source.Invalid("首页未找到唯一搜索表单，无法确定搜索地址");
        return Source.url(found.iterator().next().toString(),base.host());
    }
}
