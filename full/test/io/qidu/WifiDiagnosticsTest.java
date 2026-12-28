// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.net.*;
import java.net.InetAddress;
import java.util.Arrays;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowNetworkInfo;
import org.robolectric.shadows.ShadowNetworkCapabilities;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
public class WifiDiagnosticsTest {
    @org.robolectric.annotation.Implements(LinkProperties.class)
    public static class LegacyLink {
        @org.robolectric.annotation.Implementation protected int getMtu(){throw new AssertionError("API29 MTU query on Android 8");}
    }
    @org.robolectric.annotation.Implements(RouteInfo.class)
    public static class LegacyRoute {
        @org.robolectric.annotation.Implementation protected boolean hasGateway(){throw new AssertionError("API29 route query on Android 8");}
    }
    @Test @Config(sdk=26,shadows={LegacyLink.class,LegacyRoute.class})
    public void androidEightReportsDnsAndGatewayWithoutCallingApi29Methods()throws Exception{
        ConnectivityManager manager=RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager.class);
        shadowOf(manager).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,0,true,true));
        LinkProperties link=new LinkProperties();link.setInterfaceName("wlan0");
        ReflectionHelpers.callInstanceMethod(link,"addDnsServer",ReflectionHelpers.ClassParameter.from(InetAddress.class,InetAddress.getByName("192.168.1.1")));
        RouteInfo route=ReflectionHelpers.callConstructor(RouteInfo.class,
            ReflectionHelpers.ClassParameter.from(IpPrefix.class,new IpPrefix(InetAddress.getByName("0.0.0.0"),0)),
            ReflectionHelpers.ClassParameter.from(InetAddress.class,InetAddress.getByName("192.168.1.1")),
            ReflectionHelpers.ClassParameter.from(String.class,"wlan0"));
        link.addRoute(route);shadowOf(manager).setLinkProperties(manager.getActiveNetwork(),link);
        String report=WifiDiagnostics.describe(manager);
        assertTrue(report,report.contains("IPv4 默认路由：已配置 192.168.1.1"));
        assertTrue(report,report.contains("DNS 服务器：192.168.1.1"));
        assertTrue(report,report.contains("Android 8 不提供私人 DNS 状态接口"));
    }
    @Test public void noHttpProxyDoesNotClaimVpnIsBypassed(){
        String report=WifiDiagnostics.describe(RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager.class));
        assertTrue(report,report.contains("不表示绕过 VPN"));
        assertFalse(report,report.contains("直连（NO_PROXY）"));
    }
    @Test public void missingConnectivityServiceDoesNotClaimWifiOrDnsSuccess(){
        String report=WifiDiagnostics.describe(null);
        assertTrue(report.contains("网络信息不可用"));
        assertFalse(report.contains("Wi-Fi 已连接"));
    }
    @Test public void disconnectedNetworkDoesNotInventDnsServers(){
        ConnectivityManager manager=RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager.class);
        shadowOf(manager).setActiveNetworkInfo(null);
        String report=WifiDiagnostics.describe(manager);
        assertTrue(report,report.contains("无默认网络"));
        assertTrue(report,report.contains("DNS 服务器：不可用"));
    }
    @Test public void reportsWifiDnsAndPrivateDnsWithoutExposingPacSecrets()throws Exception{
        ConnectivityManager manager=RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager.class);
        shadowOf(manager).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,0,true,true));
        Network network=manager.getActiveNetwork();assertNotNull(network);
        NetworkCapabilities caps=ShadowNetworkCapabilities.newInstance();
        shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI);
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        shadowOf(manager).setNetworkCapabilities(network,caps);
        LinkProperties properties=new LinkProperties();
        ReflectionHelpers.callInstanceMethod(properties,"addDnsServer",ReflectionHelpers.ClassParameter.from(InetAddress.class,InetAddress.getByName("192.168.1.1")));
        ReflectionHelpers.callInstanceMethod(properties,"addDnsServer",ReflectionHelpers.ClassParameter.from(InetAddress.class,InetAddress.getByName("2001:4860:4860::8888")));
        ReflectionHelpers.callInstanceMethod(properties,"setUsePrivateDns",ReflectionHelpers.ClassParameter.from(boolean.class,true));
        ReflectionHelpers.callInstanceMethod(properties,"setPrivateDnsServerName",ReflectionHelpers.ClassParameter.from(String.class,"dns.example.org"));
        properties.setHttpProxy(ProxyInfo.buildPacProxy(Uri.parse("https://proxy.example/pac?token=private-value")));
        shadowOf(manager).setLinkProperties(network,properties);
        String report=WifiDiagnostics.describe(manager);
        assertTrue(report,report.contains("Wi-Fi 已连接"));
        assertTrue(report,report.contains("192.168.1.1"));assertTrue(report,report.contains("2001:4860:4860"));
        assertTrue(report,report.contains("私人 DNS：已启用"));assertTrue(report,report.contains("dns.example.org"));
        assertTrue(report,report.contains("PAC"));assertFalse(report,report.contains("private-value"));
        assertFalse(report,report.contains("/pac"));
    }
    @Test @Config(sdk=26) public void androidEightDoesNotCallPrivateDnsApis(){
        ConnectivityManager manager=RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager.class);
        shadowOf(manager).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,0,true,true));
        shadowOf(manager).setLinkProperties(manager.getActiveNetwork(),new LinkProperties());
        assertTrue(WifiDiagnostics.describe(manager).contains("Android 8 不提供私人 DNS 状态接口"));
    }
    @Test public void reportsConfiguredDualStackRoutesWithoutClaimingGatewayReachability()throws Exception{
        ConnectivityManager manager=RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager.class);
        shadowOf(manager).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,0,true,true));
        Network network=manager.getActiveNetwork();
        NetworkCapabilities caps=ShadowNetworkCapabilities.newInstance();
        shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI);
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        shadowOf(manager).setNetworkCapabilities(network,caps);
        LinkProperties link=new LinkProperties();link.setInterfaceName("wlan0");link.setMtu(1500);
        LinkAddress v4=ReflectionHelpers.callConstructor(LinkAddress.class,ReflectionHelpers.ClassParameter.from(String.class,"192.168.1.9/24"));
        LinkAddress v6=ReflectionHelpers.callConstructor(LinkAddress.class,ReflectionHelpers.ClassParameter.from(String.class,"2001:db8::2/64"));
        link.setLinkAddresses(Arrays.asList(v4,v6));
        RouteInfo v4Route=ReflectionHelpers.callConstructor(RouteInfo.class,
            ReflectionHelpers.ClassParameter.from(IpPrefix.class,new IpPrefix(InetAddress.getByName("0.0.0.0"),0)),
            ReflectionHelpers.ClassParameter.from(InetAddress.class,InetAddress.getByName("192.168.1.1")),
            ReflectionHelpers.ClassParameter.from(String.class,"wlan0"));
        RouteInfo v6Route=ReflectionHelpers.callConstructor(RouteInfo.class,
            ReflectionHelpers.ClassParameter.from(IpPrefix.class,new IpPrefix(InetAddress.getByName("::"),0)),
            ReflectionHelpers.ClassParameter.from(InetAddress.class,InetAddress.getByName("fe80::1")),
            ReflectionHelpers.ClassParameter.from(String.class,"wlan0"));
        link.addRoute(v4Route);link.addRoute(v6Route);shadowOf(manager).setLinkProperties(network,link);
        String report=WifiDiagnostics.describe(manager);
        assertTrue(report,report.contains("接口：wlan0"));assertTrue(report,report.contains("链路 MTU：1500"));
        assertTrue(report,report.contains("192.168.1.9/24"));assertTrue(report,report.contains("2001:db8"));
        assertTrue(report,report.contains("IPv4 默认路由：已配置"));assertTrue(report,report.contains("IPv6 默认路由：已配置"));
        assertTrue(report,report.contains("网关可达性：未主动探测"));assertTrue(report,report.contains("PMTU"));
        assertTrue(report,report.contains("互联网能力：系统声明支持"));
        assertTrue(report,report.contains("系统联网验证：未通过或尚未完成"));
    }
    @Test public void missingDefaultRouteOrMtuIsReportedAsUnknownConfiguration(){
        ConnectivityManager manager=RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager.class);
        shadowOf(manager).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,0,true,true));
        shadowOf(manager).setLinkProperties(manager.getActiveNetwork(),new LinkProperties());
        String report=WifiDiagnostics.describe(manager);
        assertTrue(report,report.contains("IPv4 默认路由：未公布"));assertTrue(report,report.contains("IPv6 默认路由：未公布"));
        assertTrue(report,report.contains("链路 MTU：未公布"));
        assertFalse(report,report.contains("网关可达性：成功"));
    }
    @Test public void defaultNetworkCallbacksResumeQueueWithoutBindingToStaleNetwork()throws Exception{
        DownloadApp app=(DownloadApp)RuntimeEnvironment.getApplication();
        ConnectivityManager manager=app.getSystemService(ConnectivityManager.class);
        shadowOf(manager).setActiveNetworkInfo(null);app.initialize();
        try{
            assertFalse(app.queue.online());
            ConnectivityManager.NetworkCallback callback=shadowOf(manager).getNetworkCallbacks().iterator().next();
            shadowOf(manager).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED,
                ConnectivityManager.TYPE_WIFI,0,true,true));
            Network wifi=manager.getActiveNetwork();
            InetAddress first=InetAddress.getByName("8.8.8.8"),recent=InetAddress.getByName("1.1.1.1");
            AddressHealth.success("example.org",recent);
            assertEquals(recent,AddressHealth.order("example.org",Arrays.asList(first,recent)).get(0));
            callback.onAvailable(wifi);assertTrue(app.queue.online());
            assertEquals(first,AddressHealth.order("example.org",Arrays.asList(first,recent)).get(0));
            AddressHealth.success("example.org",recent);callback.onLinkPropertiesChanged(wifi,new LinkProperties());
            assertEquals(first,AddressHealth.order("example.org",Arrays.asList(first,recent)).get(0));
            AddressHealth.success("example.org",recent);
            shadowOf(manager).setActiveNetworkInfo(null);callback.onLost(wifi);assertFalse(app.queue.online());
            assertEquals(first,AddressHealth.order("example.org",Arrays.asList(first,recent)).get(0));
            shadowOf(manager).setActiveNetworkInfo(ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED,
                ConnectivityManager.TYPE_MOBILE,0,true,true));
            callback.onAvailable(manager.getActiveNetwork());assertTrue(app.queue.online());
            assertNull(manager.getBoundNetworkForProcess());
        }finally{AddressHealth.clear();app.onTerminate();}
    }
}
