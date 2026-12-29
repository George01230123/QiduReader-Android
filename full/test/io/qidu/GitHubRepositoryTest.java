package io.qidu;
import org.junit.Test;
import okhttp3.*;
import static org.junit.Assert.*;
public class GitHubRepositoryTest {
 @Test public void identifiesSameRepositoryRefAndFileWithoutUnknownMirrors(){
  String expected="https://api.github.com/repos/tickmao/Novel/contents/sources/legado/full.json?ref=master";
  assertEquals(expected,GitHubRepository.api("https://cdn.jsdelivr.net/gh/tickmao/Novel@master/sources/legado/full.json"));
  assertEquals(expected,GitHubRepository.api("https://raw.githubusercontent.com/tickmao/Novel/master/sources/legado/full.json"));
 }
 @Test public void ambiguousAndUntrustedAddressesHaveNoAutomaticMapping(){
  for(String url:new String[]{"https://unknown.example/gh/a/b@main/a.json","https://cdn.jsdelivr.net/gh/a/b/a.json","https://raw.githubusercontent.com/a/b/main/a.json?token=secret","https://raw.githubusercontent.com/a/b/main/../a.json","http://raw.githubusercontent.com/a/b/main/a.json","https://raw.githubusercontent.com/a/b/main/a.json#part"})assertNull(url,GitHubRepository.api(url));
 }
 @Test public void rawMediaTypeIsOnlyAddedToOfficialContentsEndpoint(){
  Request api=new Request.Builder().url("https://api.github.com/repos/a/b/contents/a.json?ref=main").build();
  assertEquals("application/vnd.github.raw+json",GitHubRepository.prepare(api).header("Accept"));
  Request other=new Request.Builder().url("https://example.org/a.json").build();assertNull(GitHubRepository.prepare(other).header("Accept"));
  assertNull(GitHubRepository.prepare(api).header("Authorization"));
 }
 @Test public void exhaustedQuotaIsDistinctFromTlsFailureAndOrdinaryForbidden()throws Exception{
  Request request=new Request.Builder().url("https://api.github.com/repos/a/b/contents/a.json").build();
  Response exhausted=new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(403).message("Forbidden").header("X-RateLimit-Remaining","0").build();
  assertTrue(assertThrows(Source.Invalid.class,()->GitHubRepository.check(exhausted)).getMessage().contains("访问额度已用尽"));
  GitHubRepository.check(exhausted.newBuilder().removeHeader("X-RateLimit-Remaining").build());
  GitHubRepository.check(exhausted.newBuilder().request(new Request.Builder().url("https://example.org/a.json").build()).build());
 }
}
