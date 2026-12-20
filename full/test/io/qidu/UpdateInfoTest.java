// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class UpdateInfoTest{
 @Test public void stableAndPreviewChannelsAreSeparated()throws Exception{
  JSONArray a=new JSONArray()
   .put(new JSONObject().put("tag_name","v9.0.0").put("draft",true).put("assets",new JSONArray().put(new JSONObject().put("name","QiduReader-Full-9.0.0.apk"))))
   .put(new JSONObject().put("tag_name","v0.9.0-preview01").put("draft",false).put("prerelease",true).put("assets",new JSONArray().put(new JSONObject().put("name","QiduReader-Full-preview.apk"))))
   .put(new JSONObject().put("tag_name","v0.4.1-preview01").put("draft",false).put("prerelease",true).put("assets",new JSONArray().put(new JSONObject().put("name","QiduReader-Full-0.4.1-preview01.apk"))))
   .put(new JSONObject().put("tag_name","v0.3.1").put("draft",false).put("assets",new JSONArray().put(new JSONObject().put("name","QiduReader-Lite-0.3.1.apk"))))
   .put(new JSONObject().put("tag_name","v0.4.0").put("draft",false).put("assets",new JSONArray().put(new JSONObject().put("name","QiduReader-Full-0.4.0.apk"))));
  assertEquals("0.3.1",UpdateInfo.best(a,"0.3.0",false).version);
  assertEquals("0.4.1-preview01",UpdateInfo.best(a,"0.4.0-preview02",true).version);
 }
 @Test public void sharedReleaseChecksTheActualApk()throws Exception{
  JSONArray assets=new JSONArray();
  for(String name:new String[]{"QiduReader-Full-0.4.0-preview07.apk","QiduReader-Lite-0.3.4.apk",
      "QiduReader-Full-9.9.9.apk.sha256","QiduReader-Full-../../bad.apk"})
    assets.put(new JSONObject().put("name",name).put("browser_download_url","https://example.invalid"));
  JSONArray both=new JSONArray().put(new JSONObject().put("draft",false).put("tag_name","v0.3.4").put("assets",assets));
  UpdateInfo update=UpdateInfo.best(both,"0.4.0-preview06",true);
  assertEquals("0.4.0-preview07",update.version);
  assertEquals("https://github.com/George01230123/QiduReader-Android/releases/download/v0.3.4/QiduReader-Full-0.4.0-preview07.apk",update.download);
  assertNull(UpdateInfo.best(both,"0.4.0-preview07",true));
  assertEquals("0.3.4",UpdateInfo.best(both,"0.3.3",false).version);
 }
 @Test public void newFullAndLiteReleaseAssetsSelectTheCorrectUpgrade()throws Exception{
  JSONArray assets=new JSONArray()
   .put(new JSONObject().put("name","QiduReader-Full-0.4.0-preview08.apk"))
   .put(new JSONObject().put("name","QiduReader-Full-0.4.0-preview08.apk.sha256"))
   .put(new JSONObject().put("name","QiduReader-Lite-0.3.5.apk"))
   .put(new JSONObject().put("name","QiduReader-Lite-0.3.5.apk.sha256"));
  JSONArray releases=new JSONArray()
   .put(new JSONObject().put("tag_name","v0.3.5").put("draft",false).put("prerelease",false).put("assets",assets))
   .put(new JSONObject().put("tag_name","v0.4.0-preview08").put("draft",false).put("prerelease",true)
    .put("assets",new JSONArray().put(new JSONObject().put("name","QiduReader-Full-0.4.0-preview08.apk"))));

  UpdateInfo full=UpdateInfo.best(releases,"0.4.0-preview07",true);
  UpdateInfo lite=UpdateInfo.best(releases,"0.3.4",false);

  assertEquals("0.4.0-preview08",full.version);
  assertEquals("https://github.com/George01230123/QiduReader-Android/releases/download/v0.3.5/QiduReader-Full-0.4.0-preview08.apk",full.download);
  assertEquals("0.3.5",lite.version);
  assertEquals("https://github.com/George01230123/QiduReader-Android/releases/download/v0.3.5/QiduReader-Lite-0.3.5.apk",lite.download);
 }
 @Test public void rejectsMalformedAndUntrustedTags(){
  assertNull(UpdateInfo.parse("v3.0.0;https://evil",false));
  assertNull(UpdateInfo.parse("v0.4.1-preview01",false));
  assertNull(UpdateInfo.parse("v1.0.0",true));
  assertNull(UpdateInfo.best(new JSONArray(),"0.4.0-preview02",true));
 }
}
