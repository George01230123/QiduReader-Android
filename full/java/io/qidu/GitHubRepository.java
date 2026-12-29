package io.qidu;

import java.util.*;
import okhttp3.*;

/** An explicit alternative on GitHub itself, preserving owner, repository, ref and file. */
final class GitHubRepository {
 private GitHubRepository(){}
 static String api(String raw){
  try{
   HttpUrl url=Repository.address(raw);
   if(url.query()!=null||raw.indexOf('#')>=0||raw.indexOf('%')>=0||raw.contains("/../")||raw.contains("/./"))return null;
   List<String> parts=new ArrayList<>(url.pathSegments());String owner,repo,ref;
   if(url.host().equals("raw.githubusercontent.com")&&parts.size()>=4){owner=parts.remove(0);repo=parts.remove(0);ref=parts.remove(0);}
   else if(url.host().equals("cdn.jsdelivr.net")&&parts.size()>=4&&parts.remove(0).equals("gh")){
    owner=parts.remove(0);String[] at=parts.remove(0).split("@",-1);if(at.length!=2)return null;repo=at[0];ref=at[1];
   }else return null;
   if(!owner.matches("[A-Za-z0-9_-]+")||!repo.matches("[A-Za-z0-9_.-]+")||!ref.matches("[A-Za-z0-9_.-]+"))return null;
   HttpUrl.Builder api=new HttpUrl.Builder().scheme("https").host("api.github.com").addPathSegment("repos").addPathSegment(owner).addPathSegment(repo).addPathSegment("contents");
   for(String part:parts){if(part.isEmpty()||part.equals(".")||part.equals(".."))return null;api.addPathSegment(part);}
   return api.addQueryParameter("ref",ref).build().toString();
  }catch(Source.Invalid invalid){return null;}
 }
 static Request prepare(Request request){
  HttpUrl url=request.url();
  if(url.isHttps()&&url.host().equals("api.github.com")&&url.encodedPath().matches("/repos/[^/]+/[^/]+/contents/.+"))
   return request.newBuilder().header("Accept","application/vnd.github.raw+json").build();
  return request;
 }
 static void check(Response response)throws Source.Invalid{
  if(response.request().url().host().equals("api.github.com")
    &&(response.code()==429||response.code()==403&&"0".equals(response.header("X-RateLimit-Remaining"))))
   throw new Source.Invalid("GitHub 官方 API 的访问额度已用尽，请稍后重试；现有书源保持不变。这是 HTTP 限流，TLS 已建立。");
 }
}
