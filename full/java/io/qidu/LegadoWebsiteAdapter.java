// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.util.*;
import org.json.*;
import org.jsoup.nodes.Document;

/** One isolated adapter instance for one persisted rule ID. Uses the existing secure Source transport. */
final class LegadoWebsiteAdapter implements WebsiteAdapter {
    private static final String VERSION="legado-safe-3";
    private final Source source;
    private final Source.PageReader pages,landing;
    private final Source.FormReader forms;
    private final JSONObject detailRules;
    // Pagination must inspect navigation before Source removes it from chapter content.
    LegadoWebsiteAdapter(Source source)throws Exception{this(source,source::catalogPage,source::formPage,source::landingPage);}
    LegadoWebsiteAdapter(Source source,Source.PageReader pages)throws Exception{this(source,pages,(url,form)->{throw new Source.Invalid("未提供表单读取器");});}
    LegadoWebsiteAdapter(Source source,Source.PageReader pages,Source.FormReader forms)throws Exception{
        this(source,pages,forms,pages);
    }
    private LegadoWebsiteAdapter(Source source,Source.PageReader pages,Source.FormReader forms,Source.PageReader landing)throws Exception{
        this.landing=landing;
        this.source=Objects.requireNonNull(source);this.pages=Objects.requireNonNull(pages);this.forms=Objects.requireNonNull(forms);
        JSONObject raw=RuleCompat.rules(new JSONObject(source.raw));JSONObject info=raw.optJSONObject("ruleBookInfo");
        detailRules=info==null?new JSONObject():info;
    }
    @Override public Info info(){return new Info(source.id,source.name,source.host,source.group,VERSION);}
    @Override public List<BookInfo> search(String keyword)throws Exception{
        if(keyword==null||keyword.trim().isEmpty()||keyword.length()>200)throw new Source.Invalid("搜索关键词为空或过长");
        JSONArray rows=source.searchRows(keyword.trim(),pages,forms,landing);
        List<BookInfo> out=new ArrayList<>();
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i);String url=row.getString("url");
            out.add(new BookInfo(source.id,url,normalizeTitle(row.optString("name")),row.optString("author"),"",row.optString("cover"),"",url));
        }
        return Collections.unmodifiableList(out);
    }
    @Override public BookInfo details(String bookUrl)throws Exception{
        String url=Source.url(bookUrl,source.host).toString();
        if(detailRules.optString("name","").trim().isEmpty())throw new Source.Invalid("此书源未提供作品信息规则，目录和正文仍可单独使用");
        Document doc=pages.read(url);
        String name=value(doc,"name","text",160);
        if(name.isEmpty())throw new Source.Invalid("详情规则未匹配书名，请补充 ruleBookInfo.name");
        String cover=link(doc,url,"coverUrl","src"),toc=link(doc,url,"tocUrl","href");
        return new BookInfo(source.id,url,normalizeTitle(name),value(doc,"author","text",160),value(doc,"intro","text",12000),cover,
            normalizeTitle(value(doc,"lastChapter","text",160)),toc.isEmpty()?url:toc);
    }
    @Override public List<Chapter> catalog(String bookUrl)throws Exception{
        String url=Source.url(bookUrl,source.host).toString();JSONArray rows=source.rows(url,true,true,pages);List<Chapter> out=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i);String target=row.getString("url");
            if(seen.add(target))out.add(new Chapter(normalizeTitle(row.getString("name")),target));
        }
        return Collections.unmodifiableList(out);
    }
    @Override public String chapter(String title,String chapterUrl)throws Exception{
        String url=Source.url(chapterUrl,source.host).toString();String text=normalizeBody(source.downloadText(url,u->{Document doc=pages.read(u);if(u.equals(url))Source.checkHeading(title,doc);return doc;}));
        Source.validateChapter(normalizeTitle(title),text);return text;
    }
    private String value(Document doc,String key,String suffix,int max)throws Exception{
        String rule=detailRules.optString(key,"").trim();if(rule.isEmpty())return "";
        String value;try{value=new Source.Rule(rule,suffix).value(doc,false).trim();}catch(Source.Invalid unsupported){return "";}
        if(value.length()>max)throw new Source.Invalid("详情字段超过安全限制："+key);
        return value;
    }
    private String link(Document doc,String base,String key,String suffix)throws Exception{
        String value=value(doc,key,suffix,4096);if(value.isEmpty())return "";
        try{return source.resolve(base,value);}catch(Source.Invalid invalid){return "";}
    }
    static String normalizeTitle(String value){return value==null?"":value.replace('\u00a0',' ').replaceAll("[\\p{Cc}\\p{Cf}]","").replaceAll("\\s+"," ").trim();}
    static String normalizeBody(String value){
        StringBuilder out=new StringBuilder();for(String line:value.replace("\r\n","\n").replace('\r','\n').split("\n")){
            String clean=line.replace('\u00a0',' ').replaceAll("[\\p{Cf}]","").trim();if(clean.isEmpty())continue;
            if(out.length()>0)out.append('\n');out.append(clean);
        }
        return out.toString();
    }
}
