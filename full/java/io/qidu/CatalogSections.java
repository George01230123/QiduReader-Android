package io.qidu;

import java.util.*;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

/** Ignore labelled latest-chapter previews only when their links occur in the full section. */
final class CatalogSections {
 interface Address {String of(Element row)throws Source.Invalid;}
 static final class Result {final Elements rows=new Elements();int skipped;}
 private final Map<Element,Map<Element,String>> headings=new IdentityHashMap<>();
 private String heading(Element row){
  Element child=row;
  for(int depth=0;child!=null&&child.parent()!=null&&depth<16;depth++,child=child.parent()){
   Element parent=child.parent();Map<Element,String> positions=headings.get(parent);
   if(positions==null){positions=new IdentityHashMap<>();String heading="";
    for(Element sibling:parent.children()){
     if(sibling.tagName().equals("dt")||sibling.tagName().matches("h[1-6]"))heading=sibling.text().trim();
     positions.put(sibling,heading);
    }
    headings.put(parent,positions);
   }
   String found=positions.get(child);if(found!=null&&!found.isEmpty())return found;
  }
  return "";
 }
 private static boolean preview(String label){return label.contains("最新章节")||label.contains("最新更新")||label.matches(".*最新\\s*\\d{1,4}\\s*章节.*");}
 private static boolean full(String label){return !preview(label)&&(label.contains("正文")||label.contains("全部章节")||label.contains("完整目录")||label.contains("章节目录"));}
 static Result filter(Elements input,Address address){return filter(input,address,null);}
 static Result filter(Elements input,Address address,Set<String> deferred){
  CatalogSections sections=new CatalogSections();Set<String> fullLinks=new HashSet<>();Map<Element,String> labels=new IdentityHashMap<>(),urls=new IdentityHashMap<>();
  for(Element row:input){
   String label=sections.heading(row);labels.put(row,label);String url=null;try{url=address.of(row);}catch(Source.Invalid ignored){}
   urls.put(row,url);if(url!=null&&full(label))fullLinks.add(url);
  }
  Result result=new Result();
  for(Element row:input){String url=urls.get(row);if(url!=null&&preview(labels.get(row))&&(fullLinks.contains(url)||deferred!=null&&!fullLinks.isEmpty()&&deferred.size()<500)){
    if(deferred!=null)deferred.add(url);
    result.skipped++;
   }else result.rows.add(row);}
  return result;
 }
}
