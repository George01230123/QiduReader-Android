package io.qidu;

import java.net.InetAddress;
import java.util.*;
import okhttp3.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class SearchFormTransportTest {
    @Test public void searchFormUsesPostAndKeepsKeywordOutOfDiagnostics()throws Exception{
        List<Request> requests=new ArrayList<>();
        OkHttpClient client=Source.client.newBuilder().dns(h->List.of(InetAddress.getByName("8.8.8.8")))
            .addInterceptor(chain->{requests.add(chain.request());return new Response.Builder().request(chain.request())
                .protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body(ResponseBody.create(MediaType.get("text/plain; charset=utf-8"),"search results")).build();}).build();
        FormBody body=new FormBody.Builder().add("searchtype","all").add("searchkey","测试 & 书名").build();
        assertEquals("search results",Source.downloadForm(client,HttpUrl.get("https://example.org/search"),body,100));
        assertEquals("POST",requests.get(0).method());
        FormBody sent=(FormBody)requests.get(0).body();assertEquals("测试 & 书名",sent.value(1));
        assertNull(requests.get(0).url().query());
    }
    @Test public void seeOtherRedirectChangesSearchToGetWithoutSendingBodyAgain()throws Exception{
        List<Request> requests=new ArrayList<>();
        OkHttpClient client=Source.client.newBuilder().dns(h->List.of(InetAddress.getByName("8.8.8.8")))
            .addInterceptor(chain->{requests.add(chain.request());Response.Builder r=new Response.Builder().request(chain.request())
                .protocol(Protocol.HTTP_1_1).code(requests.size()==1?303:200).message("fixture")
                .body(ResponseBody.create(MediaType.get("text/plain"),"done"));
                if(requests.size()==1)r.header("Location","/results");return r.build();}).build();
        assertEquals("done",Source.downloadForm(client,HttpUrl.get("https://example.org/search"),new FormBody.Builder().add("q","key").build(),100));
        assertEquals("POST",requests.get(0).method());assertEquals("GET",requests.get(1).method());assertNull(requests.get(1).body());
    }
    @Test public void searchFormCannotFollowCrossHostRedirect()throws Exception{
        int[] requests={0};
        OkHttpClient client=Source.client.newBuilder().dns(h->List.of(InetAddress.getByName("8.8.8.8")))
            .addInterceptor(chain->{requests[0]++;return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(307).message("fixture").header("Location","https://other.example.org/search")
                .body(ResponseBody.create(MediaType.get("text/plain"),"redirect")).build();}).build();
        assertThrows(Source.Invalid.class,()->Source.downloadForm(client,HttpUrl.get("https://example.org/search"),new FormBody.Builder().add("q","key").build(),100));
        assertEquals(1,requests[0]);
    }
    @Test public void oversizedFormIsRejectedBeforeDnsOrHttp()throws Exception{
        OkHttpClient client=Source.client.newBuilder().dns(h->{throw new AssertionError("must reject before DNS");}).build();
        assertThrows(Source.Invalid.class,()->Source.downloadForm(client,HttpUrl.get("https://example.org/search"),
            new FormBody.Builder().add("q","x".repeat(4097)).build(),100));
    }
    @Test public void redirectRechecksDnsAndDoesNotLeakSearchBodyIntoFailureReport()throws Exception{
        int[] lookups={0},requests={0};
        OkHttpClient client=Source.client.newBuilder().dns(h->List.of(InetAddress.getByName(++lookups[0]==1?"8.8.8.8":"198.18.0.5")))
            .addInterceptor(chain->{requests[0]++;return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(302).message("fixture").header("Location","/results").body(ResponseBody.create(MediaType.get("text/plain"),"redirect")).build();}).build();
        Exception error=assertThrows(Repository.Blocked.class,()->Source.downloadForm(client,HttpUrl.get("https://example.org/search"),
            new FormBody.Builder().add("q","private-search-value").build(),100));
        assertEquals(2,lookups[0]);assertEquals(1,requests[0]);assertFalse(Repository.details(error).contains("private-search-value"));
    }
    @Test public void temporarySameHostRedirectPreservesFormBody()throws Exception{
        List<Request> requests=new ArrayList<>();
        OkHttpClient client=Source.client.newBuilder().dns(h->List.of(InetAddress.getByName("8.8.8.8")))
            .addInterceptor(chain->{requests.add(chain.request());Response.Builder r=new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(requests.size()==1?307:200).message("fixture").body(ResponseBody.create(MediaType.get("text/plain"),"done"));
                if(requests.size()==1)r.header("Location","/new-search");return r.build();}).build();
        Source.downloadForm(client,HttpUrl.get("https://example.org/search"),new FormBody.Builder().add("q","key").build(),100);
        assertEquals(2,requests.size());assertEquals("POST",requests.get(1).method());
        assertEquals("key",((FormBody)requests.get(1).body()).value(0));
    }
}
