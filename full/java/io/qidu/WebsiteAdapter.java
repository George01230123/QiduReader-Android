// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.util.List;

/** Common website operations; adapters never save books or alter download/reader state. */
interface WebsiteAdapter {
    final class Info {
        final String id,name,host,group,version;
        Info(String id,String name,String host,String group,String version){this.id=id;this.name=name;this.host=host;this.group=group;this.version=version;}
    }
    final class BookInfo {
        final String sourceId,url,name,author,intro,cover,latestChapter,tocUrl;
        BookInfo(String sourceId,String url,String name,String author,String intro,String cover,String latestChapter,String tocUrl){
            this.sourceId=sourceId;this.url=url;this.name=name;this.author=author;this.intro=intro;this.cover=cover;this.latestChapter=latestChapter;this.tocUrl=tocUrl;
        }
    }
    final class Chapter {
        final String title,url;
        Chapter(String title,String url){this.title=title;this.url=url;}
    }
    Info info();
    List<BookInfo> search(String keyword)throws Exception;
    BookInfo details(String bookUrl)throws Exception;
    List<Chapter> catalog(String bookUrl)throws Exception;
    String chapter(String title,String chapterUrl)throws Exception;
}
