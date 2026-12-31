package io.qidu;

import java.net.*;
import java.nio.charset.*;
import java.util.*;
import okhttp3.*;
import org.json.*;

/** Declarative GET or bounded form POST. No script evaluation, authentication or WebView. */
final class LegadoSearchRequest {
 private final HttpUrl base;
 final int resultPage;
 final DynamicSearch dynamic;
 private static int redirectMode(String code){
  String compact=code.replaceAll("\\s+","");
  if(compact.equals("cookie.removeCookie(baseUrl);so=String(result).replace(\"{{key}}\",key);varres=java.connect(so),url=res.raw().request().url()||res.url();String(url).replace(/searchid/,\"page={{page-1}}\\&$&\");"))return 1;
  if(compact.equals("so=String(result).replace(\"{{key}}\",key);varurl=java.connect(so).raw().request().url();String(url).replace(/result.*searchid/,\"result/index.php?page={{page-1}}&searchid\");"))return 2;
  return 0;
 }
 HttpUrl firstPage(HttpUrl url){
  if(resultPage==0||!url.host().equals(base.host())||url.queryParameter("searchid")==null||url.queryParameter("page")!=null)return url;
  HttpUrl.Builder b=url.newBuilder();
  if(resultPage==2){
   int start=url.encodedPath().indexOf("/result");
   if(start<0)return url;
   b.encodedPath(url.encodedPath().substring(0,start)+"/result/index.php");
  }
  return b.addQueryParameter("page","0").build();
 }
 private final String address,body;
 private final Charset charset;
 final Map<String,String> requestHeaders;
 LegadoSearchRequest(HttpUrl base,String template)throws Source.Invalid{
  if(template.length()>8192)throw invalid();
  int script=template.indexOf("@js:");
  resultPage=script<0?0:redirectMode(template.substring(script+4));
  if(resultPage!=0)template=template.substring(0,script).trim();
  this.base=base;
  dynamic=new DynamicSearch(template);template=dynamic.template;
  String root=base.newBuilder().fragment(null).query(null).build().toString().replaceFirst("/+$","");
  String target=RuleCompat.search(template.replace("{{source.getKey()}}",root).replace("{{baseUrl}}",root)),form=null;Charset encoding=StandardCharsets.UTF_8;Map<String,String> extra=Collections.emptyMap();
  if(target.matches("(?is).*(@js:|<js>|</js>).*"))throw new Source.Invalid("暂不支持此 JS 搜索脚本");
  try{
   int delimiter=target.indexOf(",{");
   if(delimiter<0){java.util.regex.Matcher m=java.util.regex.Pattern.compile(",\\s*\\{").matcher(target);if(m.find())delimiter=m.start();}
   if(delimiter>=0){
    JSONObject options=object(target.substring(delimiter+1),8192,4);target=target.substring(0,delimiter).trim();
    for(String key:new String[]{"webView","webview"}){
     if(options.has(key)&&Boolean.FALSE.equals(options.opt(key)))options.remove(key);
    }
    Iterator<String> keys=options.keys();while(keys.hasNext())if(!Arrays.asList("method","body","charset","headers").contains(keys.next()))throw invalid();
    String method=options.optString("method","GET").toUpperCase(Locale.ROOT);
    if(!method.equals("GET")&&!method.equals("POST"))throw invalid();
    String name=options.optString("charset","UTF-8").trim().toUpperCase(Locale.ROOT).replace("_","-");
    if(name.isEmpty())name="UTF-8";
    if(!Arrays.asList("UTF-8","UTF8","GBK","GB2312","GB18030").contains(name))throw invalid();
    encoding=Charset.forName(name.equals("UTF8")?"UTF-8":name);
    if(method.equals("POST")){Object value=options.opt("body");if(!(value instanceof String))throw invalid();form=(String)value;}
    else if(options.has("body"))throw invalid();
    if(options.has("headers")){Object value=options.get("headers");if(!(value instanceof JSONObject||value instanceof String))throw invalid();extra=headers(value.toString(),base.host());}
   }
   if(resultPage!=0&&form==null)throw invalid();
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
  // Android JSONTokener rejects trailing object commas accepted by desktop org.json.
  StringBuilder normalized=new StringBuilder(raw);
  for(int i=0;i<raw.length();i++){
   char c=raw.charAt(i);if(quote!=0){if(escaped)escaped=false;else if(c=='\\')escaped=true;else if(c==quote)quote=0;continue;}
   if(c=='"'||c=='\'')quote=c;
   else if(c=='{'||c=='['){if(++depth>maxDepth)throw invalid();}
   else if(c=='}'||c==']'){
    if(--depth<0)throw invalid();
    int j=i-1;while(j>=0&&Character.isWhitespace(raw.charAt(j)))j--;
    if(c=='}'&&j>0&&raw.charAt(j)==','){
     int prev=j-1;while(prev>=0&&Character.isWhitespace(raw.charAt(prev)))prev--;
     if(prev<0||"{,:".indexOf(raw.charAt(prev))>=0)throw invalid();
     normalized.setCharAt(j,' ');
    }
   }
  }
  if(depth!=0||quote!=0)throw invalid();return new JSONObject(normalized.toString());
 }
 boolean post(){return body!=null;}
 HttpUrl url(String keyword)throws Source.Invalid{
  return url(keyword,base);
 }
 HttpUrl url(String keyword,HttpUrl endpoint)throws Source.Invalid{
  checkKeyword(keyword);
  try{
   String target=address.replace("{{key}}",URLEncoder.encode(keyword,charset.name()).replace("+","%20"));
   HttpUrl url;
   if(dynamic.mode==DynamicSearch.Mode.ACTION&&target.startsWith("?")){
    String query=endpoint.encodedQuery();
    url=endpoint.newBuilder().encodedQuery((query==null||query.isEmpty()?"":query+"&")+target.substring(1)).build();
   }else url=target.isEmpty()?endpoint:endpoint.resolve(target);if(url==null)throw invalid();return Source.url(url.toString(),base.host());
  }catch(java.io.UnsupportedEncodingException impossible){throw invalid();}
 }
 FormBody form(String keyword)throws Source.Invalid{
  if(body==null)return null;checkKeyword(keyword);FormBody.Builder form=new FormBody.Builder(charset);
  String[] fields=body.split("&",-1);if(fields.length>8)throw invalid();
  try{
   for(String field:fields){int eq=field.indexOf('=');if(eq<1)throw invalid();
    String name=URLDecoder.decode(field.substring(0,eq),charset.name());String value=URLDecoder.decode(field.substring(eq+1),charset.name()).replace("{{key}}",keyword);
    if(name.length()>64||!name.matches("[A-Za-z0-9_-]+(?:\\[[A-Za-z0-9_-]*\\]){0,3}"))throw invalid();form.add(name,value);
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
   JSONObject json=object(DynamicSearch.header(raw),2048,2);if(json.length()>4)throw invalid();Map<String,String> out=new LinkedHashMap<>();
   Iterator<String> keys=json.keys();while(keys.hasNext()){
    String key=keys.next(),lower=key.toLowerCase(Locale.ROOT),canonical;
    if(lower.equals("user-agent"))canonical="User-Agent";else if(lower.equals("accept"))canonical="Accept";else if(lower.equals("accept-language"))canonical="Accept-Language";else if(lower.equals("referer"))canonical="Referer";
    else if(lower.equals("content-type")&&json.optString(key).matches("(?i)application/x-www-form-urlencoded(?:; *charset=utf-8)?"))continue;
    else if(lower.equals("x-requested-with")&&"XMLHttpRequest".equals(json.optString(key)))canonical="X-Requested-With";
    else throw invalid();
    Object field=json.get(key);if(!(field instanceof String))throw invalid();String value=(String)field;
    if(canonical.equals("Referer")&&(value.equals("$"+"{sourceUrl}")||value.equals("{{baseUrl}}")||value.equals("{{source.getKey()}}")))value="https://"+host+"/";
    if(value.length()>512||value.matches("(?s).*[\\p{Cc}{}].*")||value.chars().anyMatch(c->c>126)||value.toLowerCase(Locale.ROOT).contains("@js"))throw invalid();
    if(canonical.equals("Referer"))value=Source.url(RuleCompat.secure(value),host).toString();
    if(out.put(canonical,value)!=null)throw invalid();
   }
   return Collections.unmodifiableMap(out);
  }catch(Source.Invalid e){throw e;}catch(Exception e){throw invalid();}
 }
}
