package io.qidu;

import android.net.*;
import java.net.*;
import java.util.*;
import javax.net.SocketFactory;
import okhttp3.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,shadows=NetworkRouteTest.RouteNetwork.class)
public class NetworkRouteTest {
    @Test public void networkSwitchAlsoClosesRawDiagnosticSockets()throws Exception{
        NetworkRoute route=NetworkRoute.capture(manager);java.net.Socket socket=new java.net.Socket();
        try{route.track(socket);NetworkRoute.invalidate();assertTrue(socket.isClosed());}
        finally{route.untrack(socket);socket.close();}
    }
    @Test public void cancellationAlsoClosesRawDiagnosticSockets()throws Exception{
        Source.CallGroup group=new Source.CallGroup();java.net.Socket socket=new java.net.Socket();
        try{group.add(socket);group.cancel();assertTrue(socket.isClosed());}
        finally{group.remove(socket);socket.close();}
    }
    @Implements(Network.class) public static class RouteNetwork {
        static int dnsCalls;static String answer="8.8.8.8";static Runnable onLookup;
        static final SocketFactory sockets=SocketFactory.getDefault();
        @Implementation protected InetAddress[] getAllByName(String host)throws UnknownHostException {
            dnsCalls++;if(onLookup!=null)onLookup.run();return new InetAddress[]{InetAddress.getByName(answer)};
        }
        @Implementation protected SocketFactory getSocketFactory(){return sockets;}
    }
    ConnectivityManager manager;
    @Before public void setup(){manager=RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager.class);RouteNetwork.dnsCalls=0;RouteNetwork.answer="8.8.8.8";RouteNetwork.onLookup=null;wifi();}
    void wifi(){shadowOf(manager).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED,ConnectivityManager.TYPE_WIFI,0,true,true));}
    @Test public void capturesOneNetworkForDnsAndSockets()throws Exception{
        NetworkRoute route=NetworkRoute.capture(manager);
        assertTrue(route.bound());assertEquals("8.8.8.8",route.dns().lookup("example.org").get(0).getHostAddress());
        assertEquals(1,RouteNetwork.dnsCalls);assertSame(RouteNetwork.sockets,route.apply(Source.client).socketFactory());
        assertSame(Source.client.sslSocketFactory(),route.apply(Source.client).sslSocketFactory());
        assertSame(Source.client.hostnameVerifier(),route.apply(Source.client).hostnameVerifier());
    }
    @Test public void changedDefaultNetworkStopsOldDnsAndConnection()throws Exception{
        NetworkRoute route=NetworkRoute.capture(manager);
        shadowOf(manager).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED,ConnectivityManager.TYPE_MOBILE,0,true,true));
        assertThrows(NetworkRoute.Changed.class,route::check);
        assertThrows(NetworkRoute.Changed.class,()->route.dns().lookup("example.org"));
        assertEquals(0,RouteNetwork.dnsCalls);
    }
    @Test public void mappedVpnAnswersStillFailPublicAddressValidation()throws Exception{
        RouteNetwork.answer="198.18.0.97";
        NetworkRoute route=NetworkRoute.capture(manager);
        assertThrows(Repository.Blocked.class,()->Repository.filter(route.dns().lookup("cdn.jsdelivr.net"),null));
    }
    @Test public void noDefaultNetworkFailsRatherThanSelectingUnderlyingWifi(){
        shadowOf(manager).setActiveNetworkInfo(null);
        assertThrows(Source.Invalid.class,()->NetworkRoute.capture(manager));
    }
    @Test public void unavailableAndroidContextPreservesConfiguredTestTransport()throws Exception{
        NetworkRoute route=NetworkRoute.capture(null);
        assertFalse(route.bound());assertSame(Source.client,route.apply(Source.client));
    }
    OkHttpClient fixtureClient(java.util.concurrent.atomic.AtomicInteger requests){
        return Source.client.newBuilder().addInterceptor(chain->{requests.incrementAndGet();return new Response.Builder()
            .request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
            .body(ResponseBody.create(MediaType.get("text/plain"),"fixture body")).build();}).build();
    }
    void mobile(){shadowOf(manager).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED,ConnectivityManager.TYPE_MOBILE,0,true,true));}
    @Test public void actualTransportResolvesOnItsCapturedNetwork()throws Exception{
        java.util.concurrent.atomic.AtomicInteger requests=new java.util.concurrent.atomic.AtomicInteger();
        Repository trace=new Repository(host->{throw new AssertionError("must not use another resolver");});
        String text=NetworkTransport.get(fixtureClient(requests),HttpUrl.get("https://example.org/"),trace,r->NetworkTransport.text(r,100),NetworkRoute.capture(manager));
        assertEquals("fixture body",text);assertEquals(1,requests.get());assertEquals(1,RouteNetwork.dnsCalls);
    }
    @Test public void networkSwitchDuringLookupNeverStartsHttp()throws Exception{
        java.util.concurrent.atomic.AtomicInteger requests=new java.util.concurrent.atomic.AtomicInteger();
        NetworkRoute route=NetworkRoute.capture(manager);RouteNetwork.onLookup=this::mobile;
        assertThrows(NetworkRoute.Changed.class,()->NetworkTransport.get(fixtureClient(requests),HttpUrl.get("https://example.org/"),new Repository(),r->"unused",route));
        assertEquals(0,requests.get());
    }
    @Test public void mappedVpnAddressNeverReachesHttp()throws Exception{
        RouteNetwork.answer="198.18.0.97";java.util.concurrent.atomic.AtomicInteger requests=new java.util.concurrent.atomic.AtomicInteger();
        assertThrows(Repository.Blocked.class,()->NetworkTransport.get(fixtureClient(requests),HttpUrl.get("https://example.org/"),new Repository(),r->"unused",NetworkRoute.capture(manager)));
        assertEquals(0,requests.get());
    }
    @Test public void vpnNetworkRemainsTheDefaultInsteadOfSelectingUnderlyingWifi()throws Exception{
        NetworkCapabilities caps=ShadowNetworkCapabilities.newInstance();shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_VPN);
        shadowOf(manager).setNetworkCapabilities(manager.getActiveNetwork(),caps);
        NetworkRoute route=NetworkRoute.capture(manager);assertTrue(route.describe(),route.describe().contains("请求网络：VPN"));
        assertSame(RouteNetwork.sockets,route.apply(Source.client).socketFactory());
    }
    @Test public void networkCallbackCancelsInFlightCallsInsteadOfKeepingOldWifi()throws Exception{
        NetworkRoute route=NetworkRoute.capture(manager);
        Call call=Source.client.newCall(new Request.Builder().url("https://example.org").build());
        try{route.track(call);NetworkRoute.invalidate();assertTrue(call.isCanceled());assertThrows(NetworkRoute.Changed.class,route::check);}
        finally{route.untrack(call);}
    }
}
