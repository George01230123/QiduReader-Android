package io.qidu;

import java.net.*;
import java.nio.charset.*;
import java.util.*;
import okhttp3.*;
import org.json.*;

/** Declarative GET or bounded form POST. No script evaluation, authentication or WebView. */
final class LegadoSearchRequest {
 private final HttpUrl base;
 private final String address,body;
 private final Charset charset;
 final Map<String,String> requestHeaders;
 LegadoSearchRequest(HttpUrl base,String template)throws Source.Invalid{
  if(template.length()>8192)throw invalid();
  this.base=base;String target=template.trim(),form=null;Charset encoding=StandardCharsets.UTF_8;Map<String,String> extra=Collections.emptyMap();
  try{
   int delimiter=target.indexOf(",{");
   if(delimiter<0){java.util.regex.Matcher m=java.util.regex.Pattern.compile(",\\s*\\{").matcher(target);if(m.find())delimiter=m.start();}
   if(delimiter>=0){
    JSONObject options=object(target.substring(delimiter+1),8192,4);target=target.substring(0,delimiter).trim();
    Iterator<String> keys=options.keys();while(keys.hasNext())if(!Arrays.asList("method","body","charset","headers").contains(keys.next()))throw invalid();
    String method=options.optString("method","GET").toUpperCase(Locale.ROOT);
    if(!method.equals("GET")&&!method.equals("POST"))throw invalid();
    String name=options.optString("charset","UTF-8").toUpperCase(Locale.ROOT).replace("_","-");
    if(!Arrays.asList("UTF-8","UTF8","GBK","GB2312","GB18030").contains(name))throw invalid();
    encoding=Charset.forName(name.equals("UTF8")?"UTF-8":name);
    if(method.equals("POST")){Object value=options.opt("body");if(!(value instanceof String))throw invalid();form=(String)value;}
    else if(options.has("body"))throw invalid();
    if(options.has("headers")){Object value=options.get("headers");if(!(value instanceof JSONObject))throw invalid();extra=headers(value.toString(),base.host());}
   }
   target=target.replace("{{page}}","1");if(form!=null)form=form.replace("{{page}}","1");
   if(target.length()>2048||form!=null&&form.length()>4096||!(target+(form==null?"":form)).contains("{{key}}"))throw invalid();
   if((target+(form==null?"":form)).replace("{{key}}","").matches("(?s).*[{}\\r\\n].*"))throw invalid();
   address=target;body=form;charset=encoding;requestHeaders=extra;
   url("QIDU");if(form!=null)form("QIDU");
  }catch(Source.Invalid e){throw e;}catch(Exception e){throw invalid();}
 }
 private static Source.Invalid invalid(){return new Source.Invalid("搜索仅支持声明式 GET 或有限表单 POST、静态请求头及 UTF-8/GBK 编码");}
 private static JSONObject object(String raw,int limit,int maxDepth)throws Exception{
  if(raw.length()>limit)throw invalid();int depth=0;char quote=0;boolean escaped=false;
  for(int i=0;i<raw.length();i++){
   char c=raw.charAt(i);if(quote!=0){if(escaped)escaped=false;else if(c=='\\')escaped=true;else if(c==quote)quote=0;continue;}
   if(c=='"'||c=='\'')quote=c;
   else if(c=='{'||c=='['){if(++depth>maxDepth)throw invalid();}
   else if(c=='}'||c==']'){if(--depth<0)throw invalid();}
  }
  if(depth!=0||quote!=0)throw invalid();return new JSONObject(raw);
 }
 boolean post(){return body!=null;}
 HttpUrl url(String keyword)throws Source.Invalid{
  checkKeyword(keyword);
  try{
   String target=address.replace("{{key}}",URLEncoder.encode(keyword,charset.name()).replace("+","%20"));
   HttpUrl url=base.resolve(target);if(url==null)throw invalid();return Source.url(url.toString(),base.host());
  }catch(java.io.UnsupportedEncodingException impossible){throw invalid();}
 }
 FormBody form(String keyword)throws Source.Invalid{
  if(body==null)return null;checkKeyword(keyword);FormBody.Builder form=new FormBody.Builder(charset);
  String[] fields=body.split("&",-1);if(fields.length>8)throw invalid();
  try{
   for(String field:fields){int eq=field.indexOf('=');if(eq<1)throw invalid();
    String name=URLDecoder.decode(field.substring(0,eq),charset.name());String value=URLDecoder.decode(field.substring(eq+1),charset.name()).replace("{{key}}",keyword);
    if(!name.matches("[A-Za-z0-9_-]{1,64}"))throw invalid();form.add(name,value);
   }
   FormBody result=form.build();if(result.contentLength()>4096)throw invalid();return result;
  }catch(Source.Invalid e){throw e;}catch(Exception e){throw invalid();}
 }
 private static void checkKeyword(String value)throws Source.Invalid{
  if(value==null||value.length()>200||value.matches("(?s).*[\\p{Cc}].*"))throw invalid();
 }
 static Map<String,String> headers(String raw,String host)throws Source.Invalid{
  if(raw==null||raw.trim().isEmpty())return Collections.emptyMap();
  try{
   JSONObject json=object(raw,2048,2);if(json.length()>3)throw invalid();Map<String,String> out=new LinkedHashMap<>();
   Iterator<String> keys=json.keys();while(keys.hasNext()){
    String key=keys.next(),lower=key.toLowerCase(Locale.ROOT),canonical;
    if(lower.equals("user-agent"))canonical="User-Agent";else if(lower.equals("accept"))canonical="Accept";else if(lower.equals("referer"))canonical="Referer";else throw invalid();
    Object field=json.get(key);if(!(field instanceof String))throw invalid();String value=(String)field;
    if(value.length()>512||value.matches("(?s).*[\\p{Cc}{}].*")||value.chars().anyMatch(c->c>126)||value.toLowerCase(Locale.ROOT).contains("@js"))throw invalid();
    if(canonical.equals("Referer"))value=Source.url(value,host).toString();
    if(out.put(canonical,value)!=null)throw invalid();
   }
   return Collections.unmodifiableMap(out);
  }catch(Source.Invalid e){throw e;}catch(Exception e){throw invalid();}
 }
}
