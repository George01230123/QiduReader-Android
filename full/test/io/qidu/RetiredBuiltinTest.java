package io.qidu;

import android.content.Context;
import android.content.ContentValues;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class RetiredBuiltinTest {
 Context context;Library library;
 @Before public void open(){context=RuntimeEnvironment.getApplication();context.deleteDatabase("source_registry.db");
  context.getSharedPreferences("sources",0).edit().clear().commit();library=new Library(context);}
 @After public void close(){library.close();}
 void mark(Source source){ContentValues v=new ContentValues();v.put("name","builtin:installed:"+source.id);v.put("value",1234);library.sourceDb.insertOrThrow("migration_meta",null,v);}
 @Test public void removesOnlyUnmodifiedInstalledRuleAndPreservesBookCacheAndProgress()throws Exception{
  Source retired=new Source(CuratedWebsiteAdapterTest.rule()),other=new Source(new JSONObject(Demo.json));
  library.saveSource(retired,true);mark(retired);library.saveSource(other,false);
  Library.Catalog book=new Library.Catalog("雨停以后","https://www.17k.com/book/42.html",new JSONArray().put(new JSONObject().put("name","第一章").put("url","https://www.17k.com/chapter/42/1.html")),retired.id);
  library.store(book);library.db.edit().putString("test-progress","42%").commit();
  java.io.File sentinel=new java.io.File(context.getFilesDir(),"retired-cache-sentinel");java.nio.file.Files.write(sentinel.toPath(),new byte[]{1,2,3});
  String fingerprint=RetiredBuiltin.fingerprint(new JSONObject(retired.raw));
  RetiredBuiltin.retire(library,retired.id,fingerprint);RetiredBuiltin.retire(library,retired.id,fingerprint);
  assertNull(library.sourceEntry(retired.id));assertFalse(library.sourceEntry(other.id).enabled);
  assertEquals("雨停以后",library.load(book.id).title);assertEquals("42%",library.str("test-progress"));assertArrayEquals(new byte[]{1,2,3},java.nio.file.Files.readAllBytes(sentinel.toPath()));
 }
 @Test public void userImportedOrEditedRuleIsKept()throws Exception{
  Source original=new Source(CuratedWebsiteAdapterTest.rule());String fingerprint=RetiredBuiltin.fingerprint(new JSONObject(original.raw));
  library.saveSource(original,false);RetiredBuiltin.retire(library,original.id,fingerprint);assertNotNull(library.sourceEntry(original.id));
  mark(original);Source edited=new Source(new JSONObject(original.raw).put("bookSourceGroup","我的分类"));library.saveSource(edited,false);
  RetiredBuiltin.retire(library,original.id,fingerprint);assertEquals(edited.raw,library.sourceRaw(original.id));assertFalse(library.sourceEntry(original.id).enabled);
 }
 @Test public void fingerprintIgnoresObjectKeyOrderButDetectsChanges()throws Exception{
  java.security.MessageDigest sha=java.security.MessageDigest.getInstance("SHA-256");StringBuilder expected=new StringBuilder();
  for(byte b:sha.digest("{\"url\":\"https://example.org/a\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8)))expected.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
  assertEquals(expected.toString(),RetiredBuiltin.fingerprint(new JSONObject("{\"url\":\"https:\\/\\/example.org\\/a\"}")));
  assertEquals(RetiredBuiltin.fingerprint(new JSONObject("{\"b\":[1,{\"z\":2,\"a\":3}],\"a\":true}")),RetiredBuiltin.fingerprint(new JSONObject("{\"a\":true,\"b\":[1,{\"a\":3,\"z\":2}]}")));
  assertNotEquals(RetiredBuiltin.fingerprint(new JSONObject("{\"a\":1}")),RetiredBuiltin.fingerprint(new JSONObject("{\"a\":2}")));
 }
}
