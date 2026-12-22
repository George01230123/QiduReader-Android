// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.net.*;
import java.net.InetAddress;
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
}
