// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.app.AlertDialog;
import android.content.DialogInterface;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
public class LegalNoticeTest {
    @Test public void openingNoticeOrCancellingNeverEnqueues(){
        try(var controller=Robolectric.buildActivity(FullMain.class).setup()){
            FullMain app=controller.get();
            int[] calls={0};
            app.confirmDownloadRights(()->calls[0]++);
            AlertDialog confirm=ShadowAlertDialog.getLatestAlertDialog();
            confirm.getButton(DialogInterface.BUTTON_NEUTRAL).performClick();
            AlertDialog notice=ShadowAlertDialog.getLatestAlertDialog();
            assertNotSame(confirm,notice);notice.dismiss();
            assertTrue(confirm.isShowing());
            confirm.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertEquals(0,calls[0]);
            app.confirmDownloadRights(()->calls[0]++);
            ShadowAlertDialog.getLatestAlertDialog().getButton(DialogInterface.BUTTON_POSITIVE).performClick();
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertEquals(1,calls[0]);
        }
    }
}
