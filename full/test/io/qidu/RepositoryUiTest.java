package io.qidu;

import android.app.AlertDialog;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=34)
public class RepositoryUiTest {
 ActivityController<FullMain> controller;FullMain main;
 @Before public void open(){controller=Robolectric.buildActivity(FullMain.class).setup();main=controller.get();}
 @After public void close(){controller.pause().stop().destroy();}
 @Test public void apiFailureRetryKeepsExplicitlyChosenEndpoint()throws Exception{
  java.util.concurrent.CountDownLatch blocked=new java.util.concurrent.CountDownLatch(1),release=new java.util.concurrent.CountDownLatch(1);
  main.worker.submit(()->{blocked.countDown();try{release.await();}catch(InterruptedException ignored){Thread.currentThread().interrupt();}});
  assertTrue(blocked.await(2,java.util.concurrent.TimeUnit.SECONDS));
  try{
  String original="https://cdn.jsdelivr.net/gh/a/b@main/a.json",api=GitHubRepository.api(original);
  main.activeRepositoryUrl=original;main.activeRepositoryFetchUrl=api;
  main.fail(new Source.Invalid("仓库临时不可用"));
  ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
  Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  assertEquals(original,main.activeRepositoryUrl);assertEquals(api,main.activeRepositoryFetchUrl);
  main.panel.cancel();
  Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  assertEquals("",main.activeRepositoryUrl);assertEquals("",main.activeRepositoryFetchUrl);
  }finally{if(main.task!=null)main.task.cancel(true);release.countDown();}
 }
 @Test public void cancellingPreviewRecordsCancellationWithoutImporting()throws Exception{
  String origin="https://example.org/source.json";
  main.library.db.edit().putStringSet("sourceRepos",java.util.Collections.singleton(origin)).commit();
  main.repositoryStatus(origin,"已读取，等待确认","");
  RuleStream.Result rules=RuleStream.read(new java.io.ByteArrayInputStream(Demo.json.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
  long before=main.library.sourceCount();main.review(rules,origin).run();
  ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
  Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  assertTrue(main.repositoryStatus(origin).startsWith("已取消导入"));assertEquals(before,main.library.sourceCount());
 }
}
