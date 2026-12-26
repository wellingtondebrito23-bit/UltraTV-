package br.com.ultratv.nativeapp;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import android.graphics.*;
import android.os.SystemClock;
import android.security.keystore.*;
import android.util.Base64;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.*;
import java.util.*;

/** Private, bounded metadata cache. Source URLs are never received by this class. */
final class TitleMetadata extends SQLiteOpenHelper {
    private static final String KEY="ultracine.tmdb.meta.v1";
    private static final int LIMIT=1536,MAX_POSTER=120000;
    private static final long DAY=86400000L;
    private final Context context;
    private long blockedUntil,lastRequest;
    interface Ticket{boolean active();}
    static final class Result {
        final String description;final Bitmap poster;final String trailer;final boolean stale;
        Result(String d,Bitmap p){this(d,p,"",false);}
        Result(String d,Bitmap p,String t,boolean stale){description=d;poster=p;trailer=MetadataCore.trailerKey(t)?t:"";this.stale=stale;}
    }
    private static final class Cached {
        final long stamp;final String info,trailer;final byte[] poster;final boolean matched;
        Cached(long stamp,String info,byte[] poster,boolean matched,String trailer){this.stamp=stamp;this.info=info;this.poster=poster;this.matched=matched;this.trailer=trailer;}
        boolean fresh(long now){long age=now-stamp;return age>=0&&age<(matched?(poster==null?DAY:7*DAY):DAY/12);}
        Result result(boolean stale){return matched?new Result(info,poster==null?null:BitmapFactory.decodeByteArray(poster,0,poster.length),trailer,stale):null;}
    }
    TitleMetadata(Context c){super(c.getApplicationContext(),"title_metadata_v1.db",null,2);context=c.getApplicationContext();}
    private android.content.SharedPreferences prefs(){return context.getSharedPreferences("tmdb_private_v1",Context.MODE_PRIVATE);}
    boolean enabled(String profile){return prefs().contains(profile);}
    private static SecretKey key() throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(!ks.containsAlias(KEY)){KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");gen.init(new KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build());gen.generateKey();}
        return (SecretKey)ks.getKey(KEY,null);
    }
    void enable(String profile,String token) throws Exception{
        if(!token.matches("[A-Za-z0-9._-]{30,600}"))throw new IllegalArgumentException("Token inválido");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());c.updateAAD(profile.getBytes(StandardCharsets.UTF_8));
        String encoded=Base64.encodeToString(c.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(c.doFinal(token.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
        if(!prefs().edit().putString(profile,encoded).commit())throw new IOException("Falha ao salvar");
        blockedUntil=0;
    }
    void disable(String profile){prefs().edit().remove(profile).apply();}
    private String token(String profile)throws Exception{
        String e=prefs().getString(profile,"");if(e.isEmpty())return null;String[] parts=e.split(":");if(parts.length!=2)return null;
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)));c.updateAAD(profile.getBytes(StandardCharsets.UTF_8));
        return new String(c.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }
    @Override public void onCreate(SQLiteDatabase db){db.execSQL("CREATE TABLE metadata(k TEXT PRIMARY KEY, profile TEXT NOT NULL, stamp INTEGER NOT NULL, info TEXT NOT NULL, poster BLOB, matched INTEGER NOT NULL,trailer TEXT NOT NULL DEFAULT '')");}
    @Override public void onUpgrade(SQLiteDatabase db,int a,int b){if(a<2){db.execSQL("ALTER TABLE metadata ADD COLUMN trailer TEXT NOT NULL DEFAULT ''");db.execSQL("UPDATE metadata SET stamp=0");}}
    void clear(String profile){getWritableDatabase().delete("metadata","profile=?",new String[]{profile});}
    private String cacheKey(String profile,MetadataCore.Query q){return profile+"|"+q.key();}
    Result lookup(String profile,MetadataCore.Query query)throws Exception{return lookup(profile,query,()->true);}
    Result lookup(String profile,MetadataCore.Query query,Ticket ticket)throws Exception{
        String session=prefs().getString(profile,"");
        if(session.isEmpty()||!ticket.active()||query.title.isEmpty()||query.title.length()>240)return null;
        Ticket valid=()->ticket.active()&&session.equals(prefs().getString(profile,""));
        SQLiteDatabase db=getWritableDatabase();String k=cacheKey(profile,query);long now=System.currentTimeMillis();
        Cached old=null;
        try(Cursor cur=db.rawQuery("SELECT stamp,info,poster,matched,trailer FROM metadata WHERE k=?",new String[]{k})){
            if(cur.moveToFirst())old=new Cached(cur.getLong(0),cur.getString(1),cur.isNull(2)?null:cur.getBlob(2),cur.getInt(3)==1,cur.getString(4));
        }
        if(!valid.active())return null;
        if(old!=null&&old.fresh(now))return old.result(false);
        if(SystemClock.elapsedRealtime()<blockedUntil)return old==null?null:old.result(true);
        try{
            String token=token(profile);if(token==null||!valid.active())return null;
            String type=query.tv?"tv":"movie";
            String url="https://api.themoviedb.org/3/search/"+type+"?language=pt-BR&include_adult=false&query="+URLEncoder.encode(query.title,"UTF-8");
            if(!query.year.isEmpty())url+="&"+(query.tv?"first_air_date_year":"year")+"="+query.year;
            JSONObject first=json(url+"&page=1",token);int pages=MetadataCore.pages(first);
            if(!valid.active())return null;
            List<JSONObject> results=new ArrayList<>();results.add(first);
            if(pages>0&&pages<=MetadataCore.MAX_PAGES)for(int page=2;page<=pages;page++){
                if(!valid.active())return null;results.add(json(url+"&page="+page,token));
            }
            if(!valid.active())return null;
            JSONObject match=MetadataCore.match(query,results);
            if(match==null){write(db,profile,k,now,"",null,false,"");return null;}
            String detailUrl="https://api.themoviedb.org/3/"+type+"/"+match.getInt("id")+"?append_to_response=videos,credits&language=";
            JSONObject details=json(detailUrl+"pt-BR",token);
            if(details.optInt("id")!=match.getInt("id")||details.optBoolean("adult",false))throw new IOException("Metadado inválido");
            String path=details.optString("poster_path"),trailer=MetadataCore.officialTrailer(details);JSONObject fallback=null;byte[] poster=null;
            // Keep pt-BR first; request a single English fallback only when useful.
            if(valid.active()&&(details.optString("overview").trim().isEmpty()||!MetadataCore.posterPath(path)||trailer.isEmpty())){
                try{JSONObject en=json(detailUrl+"en-US",token);if(en.optInt("id")==match.getInt("id")&&!en.optBoolean("adult",false)){
                    fallback=en;if(!MetadataCore.posterPath(path))path=en.optString("poster_path");if(trailer.isEmpty())trailer=MetadataCore.officialTrailer(en);
                }}catch(Exception ignored){}
            }
            if(!valid.active())return null;
            if(MetadataCore.posterPath(path)){
                try{
                    byte[] raw=request("https://image.tmdb.org/t/p/w342"+path,null,700000);
                    BitmapFactory.Options opt=new BitmapFactory.Options();opt.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(raw,0,raw.length,opt);
                    if(opt.outWidth>0&&opt.outHeight>0&&opt.outWidth<=768&&opt.outHeight<=1152){
                        Bitmap image=BitmapFactory.decodeByteArray(raw,0,raw.length);
                        if(image!=null){ByteArrayOutputStream out=new ByteArrayOutputStream();image.compress(Bitmap.CompressFormat.JPEG,78,out);image.recycle();if(out.size()<=MAX_POSTER)poster=out.toByteArray();}
                    }
                }catch(IOException ignored){}
            }
            if(!valid.active())return null;
            String info=MetadataCore.description(details,query.tv,fallback);
            // Never reuse art for a potentially different provider work after a new match.
            write(db,profile,k,now,info,poster,true,trailer);
            return new Result(info,poster==null?null:BitmapFactory.decodeByteArray(poster,0,poster.length),trailer,false);
        }catch(Exception unavailable){
            if(!valid.active())return null;
            if(old!=null&&old.matched)return old.result(true);
            throw unavailable;
        }
    }
    private void write(SQLiteDatabase db,String profile,String k,long stamp,String info,byte[] poster,boolean matched,String trailer){
        ContentValues values=new ContentValues();values.put("k",k);values.put("profile",profile);values.put("stamp",stamp);values.put("info",info);values.put("poster",poster);values.put("matched",matched?1:0);values.put("trailer",MetadataCore.trailerKey(trailer)?trailer:"");
        db.insertWithOnConflict("metadata",null,values,SQLiteDatabase.CONFLICT_REPLACE);
        db.execSQL("DELETE FROM metadata WHERE k IN (SELECT k FROM metadata ORDER BY stamp DESC LIMIT -1 OFFSET "+LIMIT+")");
    }
    private JSONObject json(String url,String token)throws Exception{return new JSONObject(new String(request(url,token,1048576),StandardCharsets.UTF_8));}
    private byte[] request(String address,String token,int limit)throws IOException{
        // Only the provider's pinned HTTPS origins can receive requests. Never follow redirects.
        URL url=new URL(address);
        if(!"https".equals(url.getProtocol())||!(token==null?"image.tmdb.org".equals(url.getHost()):"api.themoviedb.org".equals(url.getHost())))throw new IOException("Origem inválida");
        if(SystemClock.elapsedRealtime()<blockedUntil)throw new IOException("Limite temporário");
        long wait=350-(SystemClock.elapsedRealtime()-lastRequest);if(wait>0)SystemClock.sleep(wait);lastRequest=SystemClock.elapsedRealtime();
        HttpURLConnection c=(HttpURLConnection)url.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(6000);
        if(token!=null){c.setRequestProperty("Authorization","Bearer "+token);c.setRequestProperty("Accept","application/json");}
        try{int status=c.getResponseCode();if(status==429){long seconds=60;try{seconds=Math.max(60,Math.min(300,Long.parseLong(c.getHeaderField("Retry-After"))));}catch(Exception ignored){}blockedUntil=SystemClock.elapsedRealtime()+seconds*1000;throw new IOException("Limite temporário");}
            if(status==401||status==403){blockedUntil=SystemClock.elapsedRealtime()+60000;throw new IOException("Autorização indisponível");}if(status!=200)throw new IOException("Resposta indisponível");
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))!=-1){if(out.size()+n>limit)throw new IOException("Resposta grande");out.write(buffer,0,n);}return out.toByteArray();}
        }finally{c.disconnect();}
    }
}
