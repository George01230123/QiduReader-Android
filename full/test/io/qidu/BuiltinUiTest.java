package io.qidu;
import android.view.*;import android.widget.*;
import org.junit.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.android.controller.ActivityController;import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=34,qualifiers="w360dp-h720dp-port-xhdpi")
public class BuiltinUiTest {
 ActivityController<FullMain> controller;FullMain main;
 @Before public void open()throws Exception{
  controller=Robolectric.buildActivity(FullMain.class).setup();main=controller.get();
 }
 @After public void close(){controller.pause().stop().destroy();}
 TextView find(View v,String text){
  if(v instanceof TextView&&text.contentEquals(((TextView)v).getText()))return (TextView)v;
  if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){TextView found=find(((ViewGroup)v).getChildAt(i),text);if(found!=null)return found;}return null;
 }
 @Test public void noBundledCuratedSourceOrRestoreEntry(){
  for(Library.SourceEntry entry:main.library.sources())assertNotEquals("17K 官方免费精选",entry.name);
  main.manage();View root=main.panel.getWindow().getDecorView();
  assertNull(find(root,"浏览内置免费精选"));assertNull(find(root,"恢复已移除的内置书源"));
  assertNotNull(find(root,"书源仓库"));
  assertThrows(java.io.FileNotFoundException.class,()->main.getAssets().open("builtin-sources.json"));
 }
 @Test public void defaultSearchSeparatesOnlineCapabilitiesFromTheCuratedIndex(){
  main.search();View root=main.panel.getWindow().getDecorView();
  assertNotNull(find(root,"笔趣阁7 · 原生在线试用"));
  assertNotNull(find(root,"起点 · 官网搜索（浏览器）"));
  assertNotNull(find(root,"番茄 · 官网搜索（浏览器）"));
  assertNull(find(root,"21 本免费精选（本地书目检索）"));
 }
 @Test public void failedSearchIsNotPresentedAsNoMatchingBooks()throws Exception{
  Source source=OnlineSources.biquge();main.library.saveSource(source,true);
  java.util.Map<String,Exception> failures=new java.util.LinkedHashMap<>();
  failures.put(source.id,new java.net.SocketException("Connection reset"));
  main.grouped(java.util.Collections.emptyMap(),failures);View root=main.panel.getWindow().getDecorView();
  assertNotNull(find(root,"搜索请求全部失败"));assertNotNull(find(root,"单独重试 · "+source.name));
  assertNull(find(root,"找到 0 本"));
 }
 @Test public void curatedCheckUsesAnIncludedTitleAndDoesNotClaimToCheckNetwork()throws Exception{
  Source source=new Source(CuratedWebsiteAdapterTest.rule());main.library.saveSource(source,true);
  main.checkSource(main.library.sourceEntry(source.id));View root=main.panel.getWindow().getDecorView();
  assertNotNull(find(root,"雨停以后"));
  assertNotNull(find(root,"本项检查本地精选书目检索，不代表官网网络、目录或正文当前可用。"));
 }
}
