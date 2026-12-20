// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.HashMap;
import java.util.Map;

/** Only private, already-downloaded chapters. Never fetch, update progress, or hold an Activity. */
final class NearbyChapters {
    private static final class Entry {
        final Object identity;
        final Book book;
        Entry(Object identity,Book book){this.identity=identity;this.book=book;}
    }
    private final Map<String,Entry> books=new HashMap<>();
    private int revision;
    private static Object identity(File directory)throws Exception{
        BasicFileAttributes index=Files.readAttributes(new File(directory,"index").toPath(),BasicFileAttributes.class);
        BasicFileAttributes text=Files.readAttributes(new File(directory,"text").toPath(),BasicFileAttributes.class);
        return java.util.Arrays.asList(index.fileKey(),index.lastModifiedTime(),index.size(),text.fileKey(),text.lastModifiedTime(),text.size());
    }
    synchronized Book take(String key,File directory){
        Entry cached=books.remove(key);
        if(cached==null)return null;
        try{if(cached.identity.equals(identity(directory)))return cached.book;}
        catch(Exception ignored){}
        cached.book.close();return null;
    }
    synchronized void clear(){
        revision++;
        for(Entry entry:books.values())entry.book.close();
        books.clear();
    }
    synchronized void warm(Library library,Library.Catalog catalog,int current){
        clear();
        int request=revision;
        for(int pos:new int[]{current+1,current-1}){
            if(pos<0||pos>=catalog.ids.size())continue;
            String key=catalog.ids.get(pos);
            Main.io.execute(()->{
                synchronized(this){if(request!=revision)return;}
                File dir=new File(library.root,key);
                Book b=null;
                try{
                    if(!library.cached(key)||new File(dir,"index").length()>524288)return;
                    Object before=identity(dir);
                    if(before==null)return;
                    b=Book.open(dir);
                    if(b.rows.size()>0)b.read(0);
                    synchronized(this){
                        if(request==revision&&before.equals(identity(dir))){
                            books.put(key,new Entry(before,b));b=null;
                        }
                    }
                }catch(Exception ignored){/* The next foreground open handles missing or corrupt files. */}
                finally{if(b!=null)b.close();}
            });
        }
    }
}
