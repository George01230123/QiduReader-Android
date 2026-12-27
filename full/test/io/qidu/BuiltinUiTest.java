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
 @Test public void freshlyInstalledAppHasABuiltinSourceWithoutRepositoryRequest(){
  boolean found=false;for(Library.SourceEntry entry:main.library.sources())if(entry.name.equals("17K 官方免费精选"))found=true;
  assertTrue("packaged source should be seeded at application startup",found);
 }
 @Test public void builtInCatalogCanBeSearchedLocallyWithoutImport()throws Exception{
  for(Library.SourceEntry entry:main.library.sources())main.library.removeSource(entry.id);
  main.library.saveSource(new Source(CuratedWebsiteAdapterTest.rule()),true);
  main.builtinBooks("仙侠");View root=main.panel.getWindow().getDecorView();
  assertNotNull(find(root,"雨停以后  作者甲"));assertNotNull(find(root,"仙侠武侠 · 免费章节"));
  assertNotNull(find(root,"查找精选书目"));assertNotNull(find(root,"全部"));
 }
 @Test public void restoreIsExplicitlyAvailableInSourceManagement(){
  main.manage();assertNotNull(find(main.panel.getWindow().getDecorView(),"恢复已移除的内置书源"));
 }
 @Test public void defaultSearchSeparatesOnlineCapabilitiesFromTheCuratedIndex(){
  main.search();View root=main.panel.getWindow().getDecorView();
  assertNotNull(find(root,"笔趣阁7 · 原生在线试用"));
  assertNotNull(find(root,"起点 · 官网搜索（浏览器）"));
  assertNotNull(find(root,"番茄 · 官网搜索（浏览器）"));
  assertNotNull(find(root,"21 本免费精选（本地书目检索）"));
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
