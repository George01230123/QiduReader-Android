// SPDX-License-Identifier: GPL-3.0-only
package io.qidu;

import android.content.*;
import android.database.*;
import android.database.sqlite.*;
import java.io.File;
import java.util.*;

/** Unified metadata index. Existing book files, source_registry.db and reader keys remain authoritative. */
final class PersonalLibrary implements AutoCloseable {
    static final String DB_NAME="personal_library.db";
    static final int DB_VERSION=1;
    static final String KIND_LOCAL="local", KIND_ONLINE="online";
    static final String[] DEFAULT_CATEGORIES={"玄幻","仙侠","都市","科幻","历史","游戏","悬疑","奇幻","轻小说","同人","其他"};
    final Context context;
    final Helper helper;
    final SQLiteDatabase db;

    PersonalLibrary(Context c){
        context=c.getApplicationContext();
        helper=new Helper(context);
        db=helper.getWritableDatabase();
        seedCategories();
    }
    static final class Helper extends SQLiteOpenHelper {
        Helper(Context c){super(c,DB_NAME,null,DB_VERSION);}
        @Override public void onCreate(SQLiteDatabase d){
            d.execSQL("CREATE TABLE books("+
                "book_id TEXT PRIMARY KEY NOT NULL,"+
                "kind TEXT NOT NULL,"+
                "title TEXT NOT NULL DEFAULT '',author TEXT NOT NULL DEFAULT '',"+
                "cover TEXT NOT NULL DEFAULT '',description TEXT NOT NULL DEFAULT '',"+
                "series_status TEXT NOT NULL DEFAULT 'unknown',format TEXT NOT NULL DEFAULT '',"+
                "source_id TEXT NOT NULL DEFAULT '',source_url TEXT NOT NULL DEFAULT '',"+
                "storage_path TEXT NOT NULL DEFAULT '',file_size INTEGER NOT NULL DEFAULT 0,"+
                "total_chapters INTEGER NOT NULL DEFAULT 0,downloaded_chapters INTEGER NOT NULL DEFAULT 0,"+
                "progress INTEGER NOT NULL DEFAULT 0,last_read INTEGER NOT NULL DEFAULT 0,"+
                "added_at INTEGER NOT NULL,updated_at INTEGER NOT NULL,favorite INTEGER NOT NULL DEFAULT 0)");
            d.execSQL("CREATE INDEX books_title ON books(title COLLATE NOCASE)");
            d.execSQL("CREATE INDEX books_author ON books(author COLLATE NOCASE)");
            d.execSQL("CREATE INDEX books_state ON books(progress,last_read,favorite)");
            d.execSQL("CREATE INDEX books_updated ON books(updated_at)");
            d.execSQL("CREATE TABLE categories(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT UNIQUE NOT NULL,created_at INTEGER NOT NULL)");
            d.execSQL("CREATE TABLE tags(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT UNIQUE NOT NULL,created_at INTEGER NOT NULL)");
            d.execSQL("CREATE TABLE book_categories(book_id TEXT NOT NULL REFERENCES books(book_id) ON DELETE CASCADE,category_id INTEGER NOT NULL REFERENCES categories(id) ON DELETE CASCADE,PRIMARY KEY(book_id,category_id))");
            d.execSQL("CREATE TABLE book_tags(book_id TEXT NOT NULL REFERENCES books(book_id) ON DELETE CASCADE,tag_id INTEGER NOT NULL REFERENCES tags(id) ON DELETE CASCADE,PRIMARY KEY(book_id,tag_id))");
            d.execSQL("CREATE INDEX book_categories_category ON book_categories(category_id,book_id)");
            d.execSQL("CREATE INDEX book_tags_tag ON book_tags(tag_id,book_id)");
            d.execSQL("CREATE TABLE migration_meta(name TEXT PRIMARY KEY NOT NULL,value INTEGER NOT NULL)");
        }
        @Override public void onUpgrade(SQLiteDatabase d,int oldVersion,int newVersion){}
    }
    static final class Entry {
        final String id,kind,title,author,cover,description,seriesStatus,format,sourceId,sourceUrl,path;
        final long size,total,downloaded,progress,lastRead,added,updated;
        final boolean favorite;
        Entry(Cursor c){
            id=c.getString(0);kind=c.getString(1);title=c.getString(2);author=c.getString(3);
            cover=c.getString(4);description=c.getString(5);seriesStatus=c.getString(6);format=c.getString(7);
            sourceId=c.getString(8);sourceUrl=c.getString(9);path=c.getString(10);size=c.getLong(11);
            total=c.getLong(12);downloaded=c.getLong(13);progress=c.getLong(14);lastRead=c.getLong(15);
            added=c.getLong(16);updated=c.getLong(17);favorite=c.getInt(18)!=0;
        }
    }
    static final class Query {
        String text="",category="",reading="all",download="all",seriesStatus="",sort="updated";
        List<String> tags=Collections.emptyList();
        int limit=50,offset=0;
    }
    private void seedCategories(){
        long now=System.currentTimeMillis();
        db.beginTransaction();
        try{
            for(String name:DEFAULT_CATEGORIES){
                ContentValues v=new ContentValues();v.put("name",name);v.put("created_at",now);
                db.insertWithOnConflict("categories",null,v,SQLiteDatabase.CONFLICT_IGNORE);
            }
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    void registerLocal(String id,String title,String format,File folder,long added){
        if(id==null||id.isEmpty())return;
        ContentValues v=new ContentValues();v.put("book_id",id);v.put("kind",KIND_LOCAL);
        v.put("title",title==null?"":title);v.put("format",format==null?"":format);
        v.put("storage_path",folder==null?"":folder.getAbsolutePath());
        v.put("file_size",folder==null?0:bytes(folder));v.put("added_at",added>0?added:System.currentTimeMillis());
        v.put("updated_at",System.currentTimeMillis());
        upsert(v);
    }
    void registerOnline(String id,String title,String author,String cover,String description,String sourceId,String sourceUrl,int chapters,int downloaded,long added){
        if(id==null||id.isEmpty())return;
        ContentValues v=new ContentValues();v.put("book_id",id);v.put("kind",KIND_ONLINE);
        v.put("title",title==null?"":title);v.put("author",author==null?"":author);
        v.put("cover",cover==null?"":cover);v.put("description",description==null?"":description);
        v.put("source_id",sourceId==null?"":sourceId);v.put("source_url",sourceUrl==null?"":sourceUrl);
        v.put("format","online");v.put("total_chapters",Math.max(0,chapters));v.put("downloaded_chapters",Math.max(0,downloaded));
        v.put("added_at",added>0?added:System.currentTimeMillis());v.put("updated_at",System.currentTimeMillis());
        upsert(v);
    }
    private void upsert(ContentValues values){
        String id=values.getAsString("book_id");long now=System.currentTimeMillis();
        Cursor old=db.query("books",new String[]{"added_at","favorite","progress","last_read","series_status"},"book_id=?",new String[]{id},null,null,null);
        try{
            if(old.moveToFirst()){
                if(!values.containsKey("added_at"))values.put("added_at",old.getLong(0));
                if(!values.containsKey("favorite"))values.put("favorite",old.getInt(1));
                if(!values.containsKey("progress"))values.put("progress",old.getInt(2));
                if(!values.containsKey("last_read"))values.put("last_read",old.getLong(3));
                if(!values.containsKey("series_status"))values.put("series_status",old.getString(4));
            }else{
                if(!values.containsKey("added_at"))values.put("added_at",now);
                if(!values.containsKey("favorite"))values.put("favorite",0);
                if(!values.containsKey("progress"))values.put("progress",0);
                if(!values.containsKey("last_read"))values.put("last_read",0);
                if(!values.containsKey("series_status"))values.put("series_status","unknown");
            }
        }finally{old.close();}
        values.put("updated_at",now);
        db.insertWithOnConflict("books",null,values,SQLiteDatabase.CONFLICT_REPLACE);
    }
    void syncLocal(File root,SharedPreferences prefs){
        if(root==null)return;
        File[] files=root.listFiles(f->f.isDirectory()&&f.getName().matches("[0-9a-fA-F]{64}")&&new File(f,"index").isFile());
        if(files==null)return;
        for(File f:files){
            String id=f.getName(),name=prefs.getString(id+"name","未命名");
            registerLocal(id,name,prefs.getString(id+"format",""),f,prefs.getLong(id+"time",f.lastModified()));
            int progress=0;
            if(prefs.contains(id+"pos")){
                int pos=Math.max(0,prefs.getInt(id+"pos",0));
                try{Book b=Book.open(f);progress=(int)Math.min(10000,Math.max(0,10000L*pos/Math.max(1,b.length)));b.close();}
                catch(Exception ignored){progress=Math.min(10000,pos);}
                updateProgress(id,progress,prefs.getLong(id+"time",0));
            }
        }
        db.insertWithOnConflict("migration_meta",null,content("name","local_v1","value",1),SQLiteDatabase.CONFLICT_REPLACE);
    }
    void updateProgress(String id,int progress,long when){
        if(id==null||id.isEmpty())return;
        ContentValues v=new ContentValues();v.put("progress",Math.max(0,Math.min(10000,progress)));v.put("last_read",when>0?when:System.currentTimeMillis());v.put("updated_at",System.currentTimeMillis());
        db.update("books",v,"book_id=?",new String[]{id});
    }
    void updateMetadata(String id,String title,String author,String description,String cover,String seriesStatus){
        ContentValues v=new ContentValues();
        if(title!=null)v.put("title",title);if(author!=null)v.put("author",author);if(description!=null)v.put("description",description);
        if(cover!=null)v.put("cover",cover);if(seriesStatus!=null)v.put("series_status",seriesStatus);
        v.put("updated_at",System.currentTimeMillis());db.update("books",v,"book_id=?",new String[]{id});
    }
    void setFavorite(String id,boolean favorite){
        ContentValues v=new ContentValues();v.put("favorite",favorite?1:0);v.put("updated_at",System.currentTimeMillis());db.update("books",v,"book_id=?",new String[]{id});
    }
    List<Entry> query(Query q){
        if(q==null)q=new Query();
        StringBuilder where=new StringBuilder("1=1");ArrayList<String> args=new ArrayList<>();
        if(q.text!=null&&!q.text.trim().isEmpty()){where.append(" AND (title LIKE ? OR author LIKE ? OR description LIKE ?)");String x="%"+q.text.trim()+"%";args.add(x);args.add(x);args.add(x);}
        if(q.category!=null&&!q.category.isEmpty()){where.append(" AND EXISTS (SELECT 1 FROM book_categories bc JOIN categories c ON c.id=bc.category_id WHERE bc.book_id=books.book_id AND c.name=?)");args.add(q.category);}
        if(q.tags!=null)for(String tag:q.tags)if(tag!=null&&!tag.isEmpty()){where.append(" AND EXISTS (SELECT 1 FROM book_tags bt JOIN tags t ON t.id=bt.tag_id WHERE bt.book_id=books.book_id AND t.name=?)");args.add(tag);}
        if("unread".equals(q.reading))where.append(" AND progress=0");
        else if("reading".equals(q.reading))where.append(" AND progress>0 AND progress<10000");
        else if("finished".equals(q.reading))where.append(" AND progress>=10000");
        if("downloaded".equals(q.download))where.append(" AND (kind='local' OR downloaded_chapters>0)");
        else if("undownloaded".equals(q.download))where.append(" AND kind='online' AND downloaded_chapters=0");
        if(q.seriesStatus!=null&&!q.seriesStatus.isEmpty()){where.append(" AND series_status=?");args.add(q.seriesStatus);}
        String order;
        switch(q.sort==null?"updated":q.sort){
            case "title":order="title COLLATE NOCASE ASC,book_id";break;
            case "author":order="author COLLATE NOCASE ASC,title COLLATE NOCASE,book_id";break;
            case "progress":order="progress DESC,updated_at DESC,book_id";break;
            case "added":order="added_at DESC,book_id";break;
            case "read":order="last_read DESC,book_id";break;
            default:order="updated_at DESC,book_id";
        }
        int limit=Math.max(1,Math.min(100,q.limit)),offset=Math.max(0,q.offset);
        ArrayList<Entry> out=new ArrayList<>();
        try(Cursor c=db.query("books",new String[]{"book_id","kind","title","author","cover","description","series_status","format","source_id","source_url","storage_path","file_size","total_chapters","downloaded_chapters","progress","last_read","added_at","updated_at","favorite"},where.toString(),args.toArray(new String[0]),null,null,order,Integer.toString(limit)+" OFFSET "+offset)){
            while(c.moveToNext())out.add(new Entry(c));
        }
        return out;
    }
    int count(Query q){
        if(q==null)q=new Query();
        return queryCount(q);
    }
    private int queryCount(Query q){
        StringBuilder where=new StringBuilder("1=1");ArrayList<String> args=new ArrayList<>();
        if(q.text!=null&&!q.text.trim().isEmpty()){where.append(" AND (title LIKE ? OR author LIKE ? OR description LIKE ?)");String x="%"+q.text.trim()+"%";args.add(x);args.add(x);args.add(x);}
        if("unread".equals(q.reading))where.append(" AND progress=0");else if("reading".equals(q.reading))where.append(" AND progress>0 AND progress<10000");else if("finished".equals(q.reading))where.append(" AND progress>=10000");
        if("downloaded".equals(q.download))where.append(" AND (kind='local' OR downloaded_chapters>0)");else if("undownloaded".equals(q.download))where.append(" AND kind='online' AND downloaded_chapters=0");
        try(Cursor c=db.rawQuery("SELECT COUNT(*) FROM books WHERE "+where,args.toArray(new String[0]))){return c.moveToFirst()?c.getInt(0):0;}
    }
    void addCategory(String name){addNamed("categories",name);}
    void addTag(String name){addNamed("tags",name);}
    void setCategory(String bookId,String name,boolean enabled){setRelation("categories","book_categories","category_id",bookId,name,enabled);}
    void setTag(String bookId,String name,boolean enabled){setRelation("tags","book_tags","tag_id",bookId,name,enabled);}
    void replaceTags(String bookId,Collection<String> names){replaceRelations("tags","book_tags","tag_id",bookId,names);}
    void replaceCategories(String bookId,Collection<String> names){replaceRelations("categories","book_categories","category_id",bookId,names);}
    private void replaceRelations(String table,String join,String col,String bookId,Collection<String> names){
        db.delete(join,"book_id=?",new String[]{bookId});
        if(names==null)return;
        for(String name:names)if(name!=null&&!name.trim().isEmpty())setRelation(table,join,col,bookId,name.trim(),true);
    }
    private void addNamed(String table,String name){
        if(name==null||name.trim().isEmpty())return;
        ContentValues v=new ContentValues();v.put("name",name.trim());v.put("created_at",System.currentTimeMillis());db.insertWithOnConflict(table,null,v,SQLiteDatabase.CONFLICT_IGNORE);
    }
    private void setRelation(String table,String join,String col,String bookId,String name,boolean enabled){
        addNamed(table,name);long id=-1;
        try(Cursor c=db.query(table,new String[]{"id"},"name=?",new String[]{name.trim()},null,null,null)){if(c.moveToFirst())id=c.getLong(0);}
        if(id<0)return;
        if(enabled){ContentValues v=new ContentValues();v.put("book_id",bookId);v.put(col,id);db.insertWithOnConflict(join,null,v,SQLiteDatabase.CONFLICT_IGNORE);}
        else db.delete(join,"book_id=? AND "+col+"=?",new String[]{bookId,Long.toString(id)});
    }
    Set<String> names(String table){
        LinkedHashSet<String> out=new LinkedHashSet<>();
        try(Cursor c=db.query(table,new String[]{"name"},null,null,null,null,"name COLLATE NOCASE")){while(c.moveToNext())out.add(c.getString(0));}
        return out;
    }
    void remove(String id){db.delete("books","book_id=?",new String[]{id});}
    static long bytes(File f){
        if(f==null||!f.exists())return 0;
        if(f.isFile())return f.length();
        long n=0;File[] list=f.listFiles();if(list!=null)for(File child:list)n+=bytes(child);return n;
    }
    static ContentValues content(String k,String v,String k2,int n){ContentValues c=new ContentValues();c.put(k,v);c.put(k2,n);return c;}
    @Override public void close(){helper.close();}
}
