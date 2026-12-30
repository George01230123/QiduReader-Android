// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.util.*;

final class BatchCheck {
    static final String[] STAGES={"搜索失败","无同名书","目录失败","无匹配章节","正文失败","正文不匹配","可用"};
    static final int PASS=6;
    int stage;
    String detail="",fingerprint="";
    void check(WebsiteAdapter adapter,String title,String chapter,String marker)throws Exception{
        List<WebsiteAdapter.BookInfo> books=adapter.search(title);
        stage=1;
        for(WebsiteAdapter.BookInfo book:books){
            if(!title.equals(book.name.trim()))continue;
            stage=2;
            List<WebsiteAdapter.Chapter> rows=adapter.catalog(book.url);
            stage=3;
            for(WebsiteAdapter.Chapter row:rows){
                if(row.title.trim().isEmpty()||!row.title.contains(chapter))continue;
                stage=4;
                String body=adapter.chapter(row.title,row.url);
                Source.validateChapter(row.title,body);
                stage=5;
                if(body.replaceAll("\\s+","").length()<300||!body.contains(marker))return;
                detail=rows.size()+" 章 · "+row.title+" · "+body.length()+" 字符";
                stage=PASS;
                return;
            }
            return;
        }
    }

    static List<Library.SourceEntry> largestGroup(List<Library.SourceEntry> all){
        Map<Long,List<Library.SourceEntry>> groups=new LinkedHashMap<>();
        List<Library.SourceEntry> largest=Collections.emptyList();
        for(Library.SourceEntry entry:all){
            List<Library.SourceEntry> group=groups.computeIfAbsent(entry.updated,k->new ArrayList<>());
            group.add(entry);
            if(group.size()>largest.size())largest=group;
        }
        return largest;
    }
}
