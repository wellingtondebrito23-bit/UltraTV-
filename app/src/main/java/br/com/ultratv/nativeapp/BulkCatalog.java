package br.com.ultratv.nativeapp;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** User-local, read-only indexed catalog. Never opens a stream or syncs this file. */
public final class BulkCatalog {
    private BulkCatalog(){}
    public static final int PAGE=36,MAX_TITLES=150000,MAX_ITEMS=600000;
    private static final long MAX_BYTES=220L*1024*1024;
    public static final List<String> CATEGORIES=Collections.unmodifiableList(Arrays.asList("Filmes","Séries","Infantil","Animes","Doramas"));
    public static final class Title {
        public final long id; public final String category,group,name;public final int items,seasons;public final String artworkId;
        Title(long id,String c,String g,String n,int i,int s){this(id,c,g,n,i,s,null);}
        Title(long id,String c,String g,String n,int i,int s,String art){this.id=id;category=c;group=g;name=n;items=i;seasons=s;artworkId=art;}
        public String label(){return name+(seasons>0?"\n"+seasons+" temp. · "+items+" ep.":"");}
    }
    public static final class Item {
        public final long id;public final String name,url;public final int season,episode;
        Item(long id,String name,int season,int episode,String url){this.id=id;this.name=name;this.season=season;this.episode=episode;this.url=url;}
        public String label(){return season>0?String.format(Locale.ROOT,"T%02d · E%02d",season,episode):name;}
        public LibraryCore.Entry entry(Title title){
            String safe=LibraryCore.source(url,null);if(safe==null||!CATEGORIES.contains(title.category))throw new IllegalArgumentException("Fonte inválida");
            String suffix=season>0&&episode>0?" "+String.format(Locale.ROOT,"S%02dE%02d",season,episode):"";
            String display=suffix.isEmpty()?LibraryCore.truncate(name,200):LibraryCore.truncate(title.name,200-suffix.length()).trim()+suffix;
            String batch="ucatalog-v1:"+title.category+":"+LibraryCore.truncate(LibraryCore.normalize(title.name),100);
            return new LibraryCore.Entry(display,safe,title.group,title.category,LibraryCore.format(safe),batch);
        }
    }
    public static boolean imported(LibraryCore.Entry e){return e!=null&&e.batch!=null&&e.batch.startsWith("ucatalog-v1:");}
    public static final class Located {
        public final Title title;public final Item item;
        Located(Title title,Item item){this.title=title;this.item=item;}
    }
    private static Located locate(SQLiteDatabase db,LibraryCore.Entry e){
        if(!imported(e)||!SeriesCore.episodic(e.category)||e.url==null||e.group==null)return null;
        String sql="SELECT t.id,t.category,t.group_name,t.title,t.episode_count,t.season_count,i.id,i.name,i.season,i.episode,i.url FROM titles t JOIN items i ON i.title_id=t.id WHERE t.category=? AND t.group_name=? AND i.url=? AND i.season>0 AND i.episode>0 LIMIT 2";
        try(Cursor q=db.rawQuery(sql,new String[]{e.category,e.group,e.url})){
            if(!q.moveToFirst())return null;
            Title t=new Title(q.getLong(0),q.getString(1),q.getString(2),q.getString(3),q.getInt(4),q.getInt(5));
            Item item=new Item(q.getLong(6),q.getString(7),q.getInt(8),q.getInt(9),q.getString(10));
            if(q.moveToNext())return null;
            LibraryCore.Entry proof=item.entry(t);
            return proof.batch.equals(e.batch)&&proof.url.equals(e.url)?new Located(t,item):null;
        }
    }
    public static Located locate(Context c,String profile,LibraryCore.Entry e){
        if(!imported(e)||!available(c,profile))return null;
        try(SQLiteDatabase db=open(c,profile)){return locate(db,e);}
    }
    private static Item numbered(SQLiteDatabase db,long title,int season,int episode){
        try(Cursor q=db.rawQuery("SELECT id,name,season,episode,url FROM items WHERE title_id=? AND season=? AND episode=? LIMIT 2",new String[]{Long.toString(title),Integer.toString(season),Integer.toString(episode)})){
            if(!q.moveToFirst())return null;
            Item item=new Item(q.getLong(0),q.getString(1),q.getInt(2),q.getInt(3),q.getString(4));return q.moveToNext()?null:item;
        }
    }
    /** Exact local-source identity; never guesses by title, jumps gaps, or mixes catalogs. */
    public static LibraryCore.Entry nextEpisode(Context c,String profile,LibraryCore.Entry current){
        if(!imported(current)||!available(c,profile))return null;
        try(SQLiteDatabase db=open(c,profile)){
            Located found=locate(db,current);if(found==null)return null;
            Item from=found.item;long title=found.title.id;
            if(from.season>999||from.episode>9999)return null;
            Item next=numbered(db,title,from.season,from.episode+1);
            if(next!=null)return next.entry(found.title);
            // A later numbered episode means a gap or ambiguous duplicate: stop safely.
            long later=number(db,"SELECT COUNT(*) FROM items WHERE title_id=? AND season=? AND episode>?",new String[]{Long.toString(title),Integer.toString(from.season),Integer.toString(from.episode)});
            if(later>0||from.season==999)return null;
            next=numbered(db,title,from.season+1,1);
            return next==null?null:next.entry(found.title);
        }
    }
    public static final class Stats {
        public final int titles,items;
        Stats(int titles,int items){this.titles=titles;this.items=items;}
    }
    private static File file(Context c,String profile){
        try{
            byte[] raw=MessageDigest.getInstance("SHA-256").digest(profile.getBytes(StandardCharsets.UTF_8));
            StringBuilder h=new StringBuilder();for(byte b:raw){h.append(Character.forDigit((b>>>4)&15,16));h.append(Character.forDigit(b&15,16));}
            return new File(c.getNoBackupFilesDir(),"ucatalog-"+h+".sqlite");
        }catch(Exception ex){throw new IllegalStateException("Perfil inválido",ex);}
    }
    public static boolean available(Context c,String profile){return file(c,profile).isFile();}
    public static void remove(Context c,String profile)throws IOException{File f=file(c,profile);if(f.exists()&&!f.delete())throw new IOException("Catálogo não removido");}
    private static SQLiteDatabase open(File f){return SQLiteDatabase.openDatabase(f.getAbsolutePath(),null,SQLiteDatabase.OPEN_READONLY|SQLiteDatabase.NO_LOCALIZED_COLLATORS);}
    private static SQLiteDatabase open(Context c,String p){return open(file(c,p));}
    private static long number(SQLiteDatabase db,String sql,String[] args){try(Cursor q=db.rawQuery(sql,args)){if(!q.moveToFirst())throw new IllegalArgumentException("Catálogo inválido");return q.getLong(0);}}
    private static void exactTable(SQLiteDatabase db,String name,String columns){
        try(Cursor q=db.rawQuery("SELECT type FROM sqlite_master WHERE name=?",new String[]{name})){if(!q.moveToFirst()||!"table".equals(q.getString(0)))throw new IllegalArgumentException("Tabela inválida");}
        try(Cursor q=db.rawQuery("SELECT "+columns+" FROM "+name+" LIMIT 0",null)){q.getColumnCount();}
    }
    private static Stats validate(File f)throws IOException{
        try(SQLiteDatabase db=open(f)){
            try(Cursor q=db.rawQuery("PRAGMA quick_check(1)",null)){if(!q.moveToFirst()||!"ok".equalsIgnoreCase(q.getString(0)))throw new IOException("Banco inválido");}
            if(number(db,"PRAGMA user_version",null)!=1)throw new IOException("Versão incompatível");
            exactTable(db,"titles","id,category,group_name,title,sort_key,episode_count,season_count");
            exactTable(db,"items","id,title_id,name,season,episode,url");exactTable(db,"meta","key,value");
            try(Cursor q=db.rawQuery("SELECT value FROM meta WHERE key=?",new String[]{"format"})){if(!q.moveToFirst()||!"UltraCine-catalog-v1".equals(q.getString(0)))throw new IOException("Formato inválido");}
            long titles=number(db,"SELECT COUNT(*) FROM titles",null),items=number(db,"SELECT COUNT(*) FROM items",null);
            if(titles<1||titles>MAX_TITLES||items<1||items>MAX_ITEMS)throw new IOException("Limites de catálogo");
            if(number(db,"SELECT COUNT(*) FROM titles WHERE category NOT IN ('Filmes','Séries','Infantil','Animes','Doramas') OR title IS NULL OR length(title)>200 OR length(title)=0 OR length(group_name)>120 OR episode_count<1 OR season_count<0",null)!=0)throw new IOException("Classificação inválida");
            if(number(db,"SELECT COUNT(*) FROM items WHERE url IS NULL OR length(url)>8192 OR (url NOT LIKE 'http://%' AND url NOT LIKE 'https://%') OR season<0 OR episode<0 OR (season=0 AND episode<>0) OR (season>0 AND episode=0) OR length(name)>200 OR length(name)=0",null)!=0)throw new IOException("Fonte inválida");
            if(number(db,"SELECT COUNT(*) FROM items LEFT JOIN titles ON items.title_id=titles.id WHERE titles.id IS NULL",null)!=0)throw new IOException("Referência inválida");
            return new Stats((int)titles,(int)items);
        }catch(RuntimeException e){throw new IOException("Catálogo inválido",e);}
    }
    /** Atomic replacement after validating a single ZIP member; raw URLs are never logged. */
    public static synchronized Stats install(Context c,String profile,InputStream source)throws IOException{
        File dst=file(c,profile),tmp=File.createTempFile("ucatalog-",".tmp",c.getNoBackupFilesDir());
        try{
            try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(source))){
                ZipEntry e=zip.getNextEntry();
                if(e==null||e.isDirectory()||!"catalog.sqlite".equals(e.getName()))throw new IOException("Formato de catálogo inválido");
                long total=0;byte[] buf=new byte[65536];int n;
                try(FileOutputStream out=new FileOutputStream(tmp)){while((n=zip.read(buf))!=-1){total+=n;if(total>MAX_BYTES)throw new IOException("Arquivo excede limite");out.write(buf,0,n);}out.getFD().sync();}
                zip.closeEntry();if(zip.getNextEntry()!=null||total<1024)throw new IOException("Arquivo inválido");
            }
            Stats stats=validate(tmp);
            // Same private directory; rename on Android/Linux replaces atomically.
            if(!tmp.renameTo(dst))throw new IOException("Falha ao instalar");
            return stats;
        }finally{if(tmp.exists())tmp.delete();}
    }
    private static final String BUNDLE_PREF="private_catalog_bootstrap_v1";
    public static final String BUNDLE_ASSET="ultracine-private/catalog.ucatalog";
    public static boolean bundledHandled(Context c){return c.getSharedPreferences(BUNDLE_PREF,Context.MODE_PRIVATE).getBoolean("handled",false);}
    /** Optional embedded catalog is only installed once, for the owner and never over a catalog already present. */
    public static synchronized Stats installBundled(Context c,String profile,InputStream source)throws IOException{
        if(!ProfileCore.OWNER.equals(profile)||bundledHandled(c))return null;
        if(available(c,profile)){c.getSharedPreferences(BUNDLE_PREF,Context.MODE_PRIVATE).edit().putBoolean("handled",true).commit();return null;}
        Stats stats=install(c,profile,source);
        c.getSharedPreferences(BUNDLE_PREF,Context.MODE_PRIVATE).edit().putBoolean("handled",true).commit();
        return stats;
    }
    private static String like(String input){return "%"+LibraryCore.normalize(input).replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%";}
    public static List<Title> search(Context c,String profile,String category,String query,int offset,int limit){return search(c,profile,category,null,query,offset,limit);}
    public static List<Title> search(Context c,String profile,String category,String group,String query,int offset,int limit){
        if(category!=null&&!CATEGORIES.contains(category))return Collections.emptyList();
        if(offset<0||offset>MAX_TITLES||limit<1||limit>PAGE+1)return Collections.emptyList();
        List<String> args=new ArrayList<>();String where=category==null?"":"category=? AND ";
        if(category!=null)args.add(category);
        if(group!=null){where+="group_name=? AND ";args.add(group);}
        String normalized=LibraryCore.normalize(query);where+="1=1";
        if(!normalized.isEmpty()){for(String word:normalized.split("\\s+")){if(args.size()>12)break;where+=" AND sort_key LIKE ? ESCAPE '\\'";args.add(like(word));}}
        args.add(Integer.toString(limit));args.add(Integer.toString(offset));
        List<Title> list=new ArrayList<>();try(SQLiteDatabase db=open(c,profile);Cursor cur=db.rawQuery("SELECT t.id,t.category,t.group_name,t.title,t.episode_count,t.season_count,i.id,i.name,i.season,i.episode,i.url FROM (SELECT id,category,group_name,title,episode_count,season_count,sort_key FROM titles WHERE "+where+" ORDER BY sort_key,id LIMIT ? OFFSET ?) t LEFT JOIN items i ON i.id=(SELECT id FROM items WHERE title_id=t.id ORDER BY season,episode,id LIMIT 1) ORDER BY t.sort_key,t.id",args.toArray(new String[0]))){
            while(cur.moveToNext()){
                Title t=new Title(cur.getLong(0),cur.getString(1),cur.getString(2),cur.getString(3),cur.getInt(4),cur.getInt(5));String art=null;
                if(!cur.isNull(6))try{art=ArtworkCore.entry(new Item(cur.getLong(6),cur.getString(7),cur.getInt(8),cur.getInt(9),cur.getString(10)).entry(t));}catch(Exception ignored){}
                list.add(new Title(t.id,t.category,t.group,t.name,t.items,t.seasons,art));
            }
        }return list;
    }
    public static final class Group {
        public final String name;public final int count;
        Group(String n,int count){name=n;this.count=count;}
    }
    public static List<Group> groups(Context c,String profile,String category){
        List<Group> out=new ArrayList<>();if(!CATEGORIES.contains(category))return out;
        try(SQLiteDatabase db=open(c,profile);Cursor q=db.rawQuery("SELECT group_name,COUNT(*) FROM titles WHERE category=? GROUP BY group_name ORDER BY group_name LIMIT 500",new String[]{category})){
            while(q.moveToNext())out.add(new Group(q.getString(0),q.getInt(1)));
        }return out;
    }
    /** Count catalog titles only; category totals are independent of search filters. */
    public static long countTitles(Context c,String profile,String category){
        if(category!=null&&!CATEGORIES.contains(category))throw new IllegalArgumentException("Categoria inválida");
        if(!available(c,profile))return 0;
        try(SQLiteDatabase db=open(c,profile)){
            return number(db,category==null?"SELECT COUNT(*) FROM titles":"SELECT COUNT(*) FROM titles WHERE category=?",category==null?null:new String[]{category});
        }
    }
    public static List<Title> suggestions(Context c,String profile){List<Title> out=new ArrayList<>();for(String cat:CATEGORIES){List<Title> one=search(c,profile,cat,"",0,2);out.addAll(one);}return out;}
    public static List<Integer> seasons(Context c,String profile,long title){
        ArrayList<Integer> out=new ArrayList<>();try(SQLiteDatabase db=open(c,profile);Cursor q=db.rawQuery("SELECT DISTINCT season FROM items WHERE title_id=? ORDER BY season",new String[]{Long.toString(title)})){while(q.moveToNext()&&out.size()<1000)out.add(q.getInt(0));}return out;
    }
    public static List<Item> items(Context c,String profile,long title,Integer season,int offset,int limit){
        ArrayList<Item> out=new ArrayList<>();if(offset<0||offset>MAX_ITEMS||limit<1||limit>PAGE+1)return out;
        String sql="SELECT id,name,season,episode,url FROM items WHERE title_id=?"+(season==null?"":" AND season=?")+" ORDER BY season,episode,id LIMIT ? OFFSET ?";
        List<String> a=new ArrayList<>();a.add(Long.toString(title));if(season!=null)a.add(Integer.toString(season));a.add(Integer.toString(limit));a.add(Integer.toString(offset));
        try(SQLiteDatabase db=open(c,profile);Cursor q=db.rawQuery(sql,a.toArray(new String[0]))){while(q.moveToNext())out.add(new Item(q.getLong(0),q.getString(1),q.getInt(2),q.getInt(3),q.getString(4)));}return out;
    }
    public static Item next(Context c,String profile,long title,Item item){
        if(item.season<=0||item.episode<=0)return null;
        try(SQLiteDatabase db=open(c,profile)){return numbered(db,title,item.season,item.episode+1);}
    }
}
