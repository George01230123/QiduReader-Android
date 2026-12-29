package io.qidu;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;

/** Retire only the exact formerly bundled rule. Never touch books, bodies or reading state. */
final class RetiredBuiltin {
 private RetiredBuiltin(){}
 static void retire(Library library){
  retire(library,Library.sourceId("www.17k.com","17K 官方免费精选"),
   "4f5d56aebfaf0c989dbff1ef833bbc57bf89fdbbe912f8dfca8abbcfc998cdb8");
 }
 static void retire(Library library,String id,String expected){
  synchronized(library){
   try(android.database.Cursor row=library.sourceDb.rawQuery("SELECT value FROM migration_meta WHERE name=?",new String[]{"builtin:installed:"+id})){
    if(!row.moveToFirst())return;
    String raw=library.sourceRaw(id);
    if(!raw.isEmpty()&&expected.equals(fingerprint(new JSONObject(raw))))library.removeSource(id);
   }catch(JSONException invalid){/* A user-modified rule must remain untouched. */}
  }
 }
 static String fingerprint(JSONObject value){
  try{
   byte[] digest=MessageDigest.getInstance("SHA-256").digest(canonical(value).getBytes(StandardCharsets.UTF_8));
   StringBuilder out=new StringBuilder();for(byte b:digest)out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();
  }catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
 }
 private static String canonical(Object value){
  if(value instanceof JSONObject){
   JSONObject object=(JSONObject)value;TreeSet<String> keys=new TreeSet<>();Iterator<String> iterator=object.keys();while(iterator.hasNext())keys.add(iterator.next());
   StringJoiner joined=new StringJoiner(",","{","}");for(String key:keys)joined.add(quote(key)+":"+canonical(object.opt(key)));return joined.toString();
  }
  if(value instanceof JSONArray){JSONArray array=(JSONArray)value;StringJoiner joined=new StringJoiner(",","[","]");for(int i=0;i<array.length();i++)joined.add(canonical(array.opt(i)));return joined.toString();}
  return value instanceof String?quote((String)value):String.valueOf(value);
 }
 private static String quote(String value){return JSONObject.quote(value).replace("\\/","/");}
}
