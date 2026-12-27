package io.qidu;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import org.json.*;

/** Developer JVM probe of the production diagnostics. Does not export response bodies. */
public final class TlsAudit {
 public static void main(String[] args)throws Exception{
  if(args.length==2&&args[0].equals("--reclassify")){
   Path file=Path.of(args[1]);if(Files.size(file)>2*1024*1024)throw new IllegalArgumentException("Report too large");
   JSONObject report=new JSONObject(Files.readString(file,StandardCharsets.UTF_8));JSONArray runs=report.getJSONArray("runs");
   for(int i=0;i<runs.length();i++){
    JSONObject run=runs.getJSONObject(i);if(!run.has("report"))continue;
    if(!run.has("statusAtCapture"))run.put("statusAtCapture",run.getInt("status"));
    run.put("status",NetworkDiagnostics.status(run.getString("report")));
   }
   report.put("classificationRecomputedAt",Instant.now().toString());
   Files.writeString(file,report.toString(2),StandardCharsets.UTF_8);System.out.println("Reclassified existing evidence; no network request");return;
  }
  if(args.length<2)throw new IllegalArgumentException("output.json https://target/ [DNS|TLS|TLS12|TLS13|HTTPS]");
  String target=Repository.address(args[1]).toString();
  NetworkDiagnostics.Mode[] modes=args.length>2?new NetworkDiagnostics.Mode[]{NetworkDiagnostics.Mode.valueOf(args[2])}:
    new NetworkDiagnostics.Mode[]{NetworkDiagnostics.Mode.DNS,NetworkDiagnostics.Mode.TLS,NetworkDiagnostics.Mode.TLS12,NetworkDiagnostics.Mode.TLS13,NetworkDiagnostics.Mode.HTTPS};
  JSONObject result=new JSONObject().put("startedAt",Instant.now().toString()).put("target",NetworkTransport.redacted(target))
    .put("environment","Developer JVM; not Android/Mate50; system DNS; direct app HTTP policy; OS/VPN routing unchanged")
    .put("java",System.getProperty("java.version")).put("os",System.getProperty("os.name"));
  JSONArray runs=new JSONArray();result.put("runs",runs);Path output=Path.of(args[0]);
  for(NetworkDiagnostics.Mode mode:modes){
   System.out.println("Testing "+mode+" "+NetworkTransport.redacted(target));
   JSONObject run=new JSONObject().put("mode",mode.name()).put("startedAt",Instant.now().toString());
   try{String report=NetworkDiagnostics.run(target,mode);run.put("status",NetworkDiagnostics.status(report)).put("report",report);}
   catch(Exception failure){run.put("status",2).put("error",Repository.explain(failure));}
   runs.put(run);result.put("updatedAt",Instant.now().toString());Files.writeString(output,result.toString(2),StandardCharsets.UTF_8);
   System.out.println("Completed "+mode+" status="+run.getInt("status"));
  }
 }
}
