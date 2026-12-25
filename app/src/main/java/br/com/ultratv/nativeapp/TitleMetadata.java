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

/** Private, bounded metadata cache. Source URLs are never received by this class. */
final class TitleMetadata extends SQLiteOpenHelper {
    private static final String KEY="ultracine.tmdb.meta.v1";
    private static final int LIMIT=1024,MAX_POSTER=120000;
    private static final long DAY=86400000L;
    private final Context context;
    private long blockedUntil,lastRequest;
    static final class Result {
        final String description;final Bitmap poster;
        Result(String d,Bitmap p){description=d;poster=p;}
    }
    TitleMetadata(Context c){super(c.getApplicationContext(),"title_metadata_v1.db",null,1);context=c.getApplicationContext();}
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
    }
    void disable(String profile){prefs().edit().remove(profile).apply();}
    private String token(String profile)throws Exception{
        String e=prefs().getString(profile,"");if(e.isEmpty())return null;String[] parts=e.split(":");if(parts.length!=2)return null;
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)));c.updateAAD(profile.getBytes(StandardCharsets.UTF_8));
        return new String(c.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }
    @Override public void onCreate(SQLiteDatabase db){db.execSQL("CREATE TABLE metadata(k TEXT PRIMARY KEY, profile TEXT NOT NULL, stamp INTEGER NOT NULL, info TEXT NOT NULL, poster BLOB, matched INTEGER NOT NULL)");}
    @Override public void onUpgrade(SQLiteDatabase db,int a,int b){}
    void clear(String profile){getWritableDatabase().delete("metadata","profile=?",new String[]{profile});}
    private String cacheKey(String profile,MetadataCore.Query q){return profile+"|"+q.key();}
    Result lookup(String profile,MetadataCore.Query query)throws Exception{
        if(!enabled(profile)||query.title.isEmpty()||query.title.length()>240)return null;
        SQLiteDatabase db=getWritableDatabase();String k=cacheKey(profile,query);long now=System.currentTimeMillis();
        try(Cursor cur=db.rawQuery("SELECT stamp,info,poster,matched FROM metadata WHERE k=?",new String[]{k})){
            if(cur.moveToFirst()&&now-cur.getLong(0)<(cur.getInt(3)==1&&!cur.isNull(2)?30*DAY:DAY)){
                if(cur.getInt(3)==0)return null;
                byte[] bytes=cur.getBlob(2);return new Result(cur.getString(1),bytes==null?null:BitmapFactory.decodeByteArray(bytes,0,bytes.length));
            }
        }
        if(SystemClock.elapsedRealtime()<blockedUntil)return null;
        String token=token(profile);if(token==null)return null;
        String type=query.tv?"tv":"movie";
        String url="https://api.themoviedb.org/3/search/"+type+"?language=pt-BR&include_adult=false&query="+URLEncoder.encode(query.title,"UTF-8");
        if(!query.year.isEmpty())url+="&"+(query.tv?"first_air_date_year":"year")+"="+query.year;
        JSONObject match=MetadataCore.match(query,json(url,token));
        if(!enabled(profile))return null;
        if(match==null){write(db,profile,k,now,"",null,false);return null;}
        JSONObject details=json("https://api.themoviedb.org/3/"+type+"/"+match.getInt("id")+"?language=pt-BR",token);
        if(details.optInt("id")!=match.getInt("id"))throw new IOException("Metadado inválido");
        String path=details.optString("poster_path");byte[] poster=null;
        if(MetadataCore.posterPath(path)&&enabled(profile)){
            try{
                byte[] raw=request("https://image.tmdb.org/t/p/w342"+path,null,700000);
                BitmapFactory.Options opt=new BitmapFactory.Options();opt.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(raw,0,raw.length,opt);
                if(opt.outWidth>0&&opt.outHeight>0&&opt.outWidth<=1024&&opt.outHeight<=1600){
                    Bitmap image=BitmapFactory.decodeByteArray(raw,0,raw.length);
                    if(image!=null){ByteArrayOutputStream out=new ByteArrayOutputStream();image.compress(Bitmap.CompressFormat.JPEG,78,out);image.recycle();if(out.size()<=MAX_POSTER)poster=out.toByteArray();}
                }
            }catch(IOException ignored){/* metadata still useful without a poster */}
        }
        if(!enabled(profile))return null;
        String info=MetadataCore.description(details,query.tv);write(db,profile,k,now,info,poster,true);
        return new Result(info,poster==null?null:BitmapFactory.decodeByteArray(poster,0,poster.length));
    }
    private void write(SQLiteDatabase db,String profile,String k,long stamp,String info,byte[] poster,boolean matched){
        ContentValues values=new ContentValues();values.put("k",k);values.put("profile",profile);values.put("stamp",stamp);values.put("info",info);values.put("poster",poster);values.put("matched",matched?1:0);
        db.insertWithOnConflict("metadata",null,values,SQLiteDatabase.CONFLICT_REPLACE);
        db.execSQL("DELETE FROM metadata WHERE k IN (SELECT k FROM metadata ORDER BY stamp DESC LIMIT -1 OFFSET "+LIMIT+")");
    }
    private JSONObject json(String url,String token)throws Exception{return new JSONObject(new String(request(url,token,512000),StandardCharsets.UTF_8));}
    private byte[] request(String address,String token,int limit)throws IOException{
        // Only the provider's pinned HTTPS origins can receive requests. Never follow redirects.
        URL url=new URL(address);
        if(!"https".equals(url.getProtocol())||!(token==null?"image.tmdb.org".equals(url.getHost()):"api.themoviedb.org".equals(url.getHost())))throw new IOException("Origem inválida");
        if(SystemClock.elapsedRealtime()<blockedUntil)throw new IOException("Limite temporário");
        long wait=350-(SystemClock.elapsedRealtime()-lastRequest);if(wait>0)SystemClock.sleep(wait);lastRequest=SystemClock.elapsedRealtime();
        HttpURLConnection c=(HttpURLConnection)url.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(6000);
        if(token!=null){c.setRequestProperty("Authorization","Bearer "+token);c.setRequestProperty("Accept","application/json");}
        try{int status=c.getResponseCode();if(status==429){blockedUntil=SystemClock.elapsedRealtime()+60000;throw new IOException("Limite temporário");}if(status!=200)throw new IOException("Resposta indisponível");
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))!=-1){if(out.size()+n>limit)throw new IOException("Resposta grande");out.write(buffer,0,n);}return out.toByteArray();}
        }finally{c.disconnect();}
    }
}
