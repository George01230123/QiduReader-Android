package io.qidu;

import android.net.ConnectivityManager;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class OfflineTest {
    @Test public void disconnectedDeviceNeverQueriesDns(){
        ConnectivityManager cm=RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager.class);
        Shadows.shadowOf(cm).setActiveNetworkInfo(null);
        Repository repo=new Repository(h->{throw new AssertionError("unexpected DNS");},cm);
        Repository.Failure error=assertThrows(Repository.Failure.class,()->repo.load("https://example.org/rules"));
        assertTrue(error.details,error.getMessage().contains("网络已断开"));
        assertTrue(error.details.contains("DNS 未执行"));
    }
}
