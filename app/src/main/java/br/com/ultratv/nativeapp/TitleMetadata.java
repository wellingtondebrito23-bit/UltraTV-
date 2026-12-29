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
    private long blockedUntil,offlineUntil,lastRequest;
    private final Map<String,Long> authBlockedUntil=new java.util.concurrent.ConcurrentHashMap<>();
    private static final class ProviderFailure extends IOException {
        final MetadataHealth.State state;ProviderFailure(MetadataHealth.State state){super(state.name());this.state=state;}
    }
    interface Ticket{boolean active();}
    static final class Result {
        final String description;final Bitmap poster;final String trailer;final boolean stale;final String notice;
        Result(String d,Bitmap p){this(d,p,"",false);}
        Result(String d,Bitmap p,String t,boolean stale){this(d,p,t,stale,"");}
        Result(String d,Bitmap p,String t,boolean stale,String notice){description=d;poster=p;trailer=MetadataCore.trailerKey(t)?t:"";this.stale=stale;this.notice=notice;}
    }
    private static final class Cached {
        final long stamp;final String info,trailer;final byte[] poster;final boolean matched;final int providerId;
        Cached(long stamp,String info,byte[] poster,boolean matched,String trailer,int providerId){this.stamp=stamp;this.info=info;this.poster=poster;this.matched=matched;this.trailer=trailer;this.providerId=providerId;}
        boolean fresh(long now){long age=now-stamp;return age>=0&&age<(matched?(poster==null?DAY:7*DAY):DAY/12);}
        Result result(boolean stale,String notice){return matched?new Result(info,poster==null?null:BitmapFactory.decodeByteArray(poster,0,poster.length),trailer,stale,notice):new Result("Nenhuma correspondência exata encontrada. Você pode vincular o ID correto.",null); }
    }
    TitleMetadata(Context c){super(c.getApplicationContext(),"title_metadata_v1.db",null,4);context=c.getApplicationContext();}
    private android.content.SharedPreferences prefs(){return context.getSharedPreferences("tmdb_private_v1",Context.MODE_PRIVATE);}
    boolean enabled(String profile){return prefs().contains(profile);}
    private static SecretKey key() throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(!ks.containsAlias(KEY)){KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");gen.init(new KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build());gen.generateKey();}
        return (SecretKey)ks.getKey(KEY,null);
    }
    void enable(String profile,String token) throws Exception{
        token=MetadataHealth.normalizeToken(token);if(token==null)throw new IllegalArgumentException("Token inválido");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());c.updateAAD(profile.getBytes(StandardCharsets.UTF_8));
        String encoded=Base64.encodeToString(c.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(c.doFinal(token.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
        if(!prefs().edit().putString(profile,encoded).commit())throw new IOException("Falha ao salvar");
        authBlockedUntil.remove(profile);
    }
    /** Verification sends only the candidate credential to TMDB configuration, no title or source. */
    private MetadataHealth.State verifyToken(String candidate){
        if(candidate==null)return MetadataHealth.State.INVALID_FORMAT;
        try{
            JSONObject config=json("https://api.themoviedb.org/3/configuration",candidate);
            return MetadataHealth.configurationValid(config)?MetadataHealth.State.VERIFIED:MetadataHealth.State.SERVICE;
        }catch(ProviderFailure e){return e.state;}
        catch(java.net.UnknownHostException|java.net.SocketTimeoutException|java.net.ConnectException e){return MetadataHealth.State.OFFLINE;}
        catch(javax.net.ssl.SSLException e){return MetadataHealth.State.OFFLINE;}
        catch(IOException e){return MetadataHealth.State.OFFLINE;}
        catch(Exception e){return MetadataHealth.State.SERVICE;}
    }
    interface Verifier{MetadataHealth.State verify(String credential);}
    MetadataHealth.State verifyAndEnable(String profile,String candidate,Ticket ticket){
        return verifyAndEnable(profile,candidate,ticket,this::verifyToken);
    }
    MetadataHealth.State verifyAndEnable(String profile,String candidate,Ticket ticket,Verifier verifier){
        String normalized=MetadataHealth.normalizeToken(candidate);
        if(!ticket.active())return MetadataHealth.State.CANCELLED;
        if(normalized==null)return MetadataHealth.State.INVALID_FORMAT;
        MetadataHealth.State state=verifier.verify(normalized);
        if(!ticket.active())return MetadataHealth.State.CANCELLED;
        if(state!=MetadataHealth.State.VERIFIED)return state;
        try{enable(profile,normalized);return MetadataHealth.State.VERIFIED;}
        catch(Exception e){return MetadataHealth.State.STORAGE;}
    }
    MetadataHealth.State checkSaved(String profile){
        if(!enabled(profile))return MetadataHealth.State.INACTIVE;
        try{
            MetadataHealth.State checked=verifyToken(token(profile));
            if(checked==MetadataHealth.State.VERIFIED)authBlockedUntil.remove(profile);
            return checked;
        }catch(Exception e){return MetadataHealth.State.STORAGE;}
    }
    MetadataHealth.Coverage coverage(String profile){
        // This is the bounded, local cache, NOT total catalog coverage.
        try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*),COALESCE(SUM(CASE WHEN matched=1 THEN 1 ELSE 0 END),0),COALESCE(SUM(CASE WHEN matched=1 AND poster IS NOT NULL THEN 1 ELSE 0 END),0),COALESCE(SUM(CASE WHEN matched=0 THEN 1 ELSE 0 END),0) FROM metadata WHERE profile=?",new String[]{profile})){
            if(!c.moveToFirst())return new MetadataHealth.Coverage(0,0,0,0);
            return new MetadataHealth.Coverage(c.getLong(0),c.getLong(1),c.getLong(2),c.getLong(3));
        }
    }
    void disable(String profile){prefs().edit().remove(profile).apply();authBlockedUntil.remove(profile);}
    private String token(String profile)throws Exception{
        String e=prefs().getString(profile,"");if(e.isEmpty())return null;String[] parts=e.split(":");if(parts.length!=2)return null;
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)));c.updateAAD(profile.getBytes(StandardCharsets.UTF_8));
        return new String(c.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }
    private void createLinks(SQLiteDatabase db){db.execSQL("CREATE TABLE IF NOT EXISTS manual_link(k TEXT PRIMARY KEY,profile TEXT NOT NULL,provider_id INTEGER NOT NULL)");}
    @Override public void onCreate(SQLiteDatabase db){db.execSQL("CREATE TABLE metadata(k TEXT PRIMARY KEY, profile TEXT NOT NULL, stamp INTEGER NOT NULL, info TEXT NOT NULL, poster BLOB, matched INTEGER NOT NULL,trailer TEXT NOT NULL DEFAULT '',provider_id INTEGER NOT NULL DEFAULT 0)");createLinks(db);}
    @Override public void onUpgrade(SQLiteDatabase db,int a,int b){if(a<2){db.execSQL("ALTER TABLE metadata ADD COLUMN trailer TEXT NOT NULL DEFAULT ''");db.execSQL("UPDATE metadata SET stamp=0");}if(a<3)createLinks(db);if(a<4){db.execSQL("ALTER TABLE metadata ADD COLUMN provider_id INTEGER NOT NULL DEFAULT 0");db.execSQL("DELETE FROM metadata WHERE matched=0");}}
    void clear(String profile){
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{db.delete("metadata","profile=?",new String[]{profile});db.delete("manual_link","profile=?",new String[]{profile});db.setTransactionSuccessful();}finally{db.endTransaction();}
    }
    static final class ManualChoice{
        final int id;final String label,profile,key,session;
        private ManualChoice(int id,String label,String profile,String key,String session){this.id=id;this.label=label;this.profile=profile;this.key=key;this.session=session;}
    }
    interface ManualProbe{JSONObject fetch(String url,String token)throws Exception;}
    ManualChoice probeManual(String profile,MetadataCore.Query q,int id,Ticket ticket)throws Exception{
        return probeManual(profile,q,id,ticket,this::json);
    }
    ManualChoice probeManual(String profile,MetadataCore.Query q,int id,Ticket ticket,ManualProbe probe)throws Exception{
        String session=prefs().getString(profile,"");
        if(session.isEmpty()||!q.canLink()||id<=0||!ticket.active())return null;
        String bearer=token(profile);if(bearer==null)return null;
        // Explicit user-selected ID only; do not send the private title.
        JSONObject detail=probe.fetch("https://api.themoviedb.org/3/"+(q.tv?"tv":"movie")+"/"+id+"?language=pt-BR",bearer);
        String label=MetadataHealth.confirmationLabel(detail,q.tv,id);
        if(label==null||!ticket.active()||!session.equals(prefs().getString(profile,"")))return null;
        return new ManualChoice(id,label,profile,cacheKey(profile,q),session);
    }
    boolean saveManual(ManualChoice choice,Ticket ticket){
        if(choice==null||!ticket.active()||!choice.session.equals(prefs().getString(choice.profile,"")))return false;
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            long count=android.database.DatabaseUtils.longForQuery(db,"SELECT COUNT(*) FROM manual_link WHERE profile=? AND k<>?",new String[]{choice.profile,choice.key});
            if(count>=4096)return false;
            ContentValues row=new ContentValues();row.put("k",choice.key);row.put("profile",choice.profile);row.put("provider_id",choice.id);
            if(db.insertWithOnConflict("manual_link",null,row,SQLiteDatabase.CONFLICT_REPLACE)==-1)return false;
            db.delete("metadata","k=? AND profile=?",new String[]{choice.key,choice.profile});
            db.setTransactionSuccessful();return true;
        }finally{db.endTransaction();}
    }
    void removeManual(String profile,MetadataCore.Query q){
        SQLiteDatabase db=getWritableDatabase();String[] args={cacheKey(profile,q),profile};db.beginTransaction();
        try{db.delete("manual_link","k=? AND profile=?",args);db.delete("metadata","k=? AND profile=?",args);db.setTransactionSuccessful();}finally{db.endTransaction();}
    }
    int linkedId(String profile,MetadataCore.Query q){return manualId(getReadableDatabase(),cacheKey(profile,q),profile);}
    private int manualId(SQLiteDatabase db,String key,String profile){
        try(Cursor c=db.rawQuery("SELECT provider_id FROM manual_link WHERE k=? AND profile=?",new String[]{key,profile})){return c.moveToFirst()?c.getInt(0):-1;}
    }
    private String cacheKey(String profile,MetadataCore.Query q){return profile+"|"+q.metadataKey();}
    Result lookup(String profile,MetadataCore.Query query)throws Exception{return lookup(profile,query,()->true);}
    Result lookup(String profile,MetadataCore.Query query,Ticket ticket)throws Exception{return lookup(profile,query,ticket,false);}
    Result lookup(String profile,MetadataCore.Query query,Ticket ticket,boolean force)throws Exception{
        return lookup(profile,query,ticket,force,this::json,this::downloadPoster);
    }
    interface PosterProbe{byte[] fetch(String path)throws Exception;}
    private Result failure(Cached old,String message){
        return old!=null&&old.matched?old.result(true,message):new Result(message,null);
    }
    // Probes make the real cache/lookup path testable with synthetic data and zero network access.
    Result lookup(String profile,MetadataCore.Query query,Ticket ticket,boolean force,ManualProbe probe,PosterProbe posters)throws Exception{
        String session=prefs().getString(profile,"");
        if(session.isEmpty()||!ticket.active()||query.title.isEmpty()||query.title.length()>240)return null;
        Ticket valid=()->ticket.active()&&session.equals(prefs().getString(profile,""));
        SQLiteDatabase db=getWritableDatabase();String k=cacheKey(profile,query);long now=System.currentTimeMillis();
        Cached old=null;
        try(Cursor cur=db.rawQuery("SELECT stamp,info,poster,matched,trailer,provider_id FROM metadata WHERE k=? AND profile=?",new String[]{k,profile})){
            if(cur.moveToFirst())old=new Cached(cur.getLong(0),cur.getString(1),cur.isNull(2)?null:cur.getBlob(2),cur.getInt(3)==1,cur.getString(4),cur.getInt(5));
        }
        if(!valid.active())return null;
        if(!force&&old!=null&&old.fresh(now))return old.result(false,"");
        long clock=SystemClock.elapsedRealtime();
        if(clock<blockedUntil)return failure(old,MetadataHealth.State.RATE_LIMITED.message);
        Long authLimit=authBlockedUntil.get(profile);
        if(authLimit!=null&&clock<authLimit)return failure(old,MetadataHealth.State.UNAUTHORIZED.message);
        if(clock<offlineUntil)return failure(old,MetadataHealth.State.OFFLINE.message);
        int selected=0;
        try{
            String token;
            try{token=token(profile);}catch(Exception e){return failure(old,MetadataHealth.State.STORAGE.message);}
            if(token==null)return failure(old,MetadataHealth.State.STORAGE.message);
            if(!valid.active())return null;
            String type=query.tv?"tv":"movie";
            selected=manualId(db,k,profile);
            if(selected<=0){
                String url="https://api.themoviedb.org/3/search/"+type+"?language=pt-BR&include_adult=false&query="+URLEncoder.encode(query.title,"UTF-8");
                if(!query.year.isEmpty())url+="&"+(query.tv?"first_air_date_year":"year")+"="+query.year;
                JSONObject first=probe.fetch(url+"&page=1",token);int pages=MetadataCore.pages(first);
                if(!valid.active())return null;
                List<JSONObject> results=new ArrayList<>();results.add(first);
                if(pages>0&&pages<=MetadataCore.MAX_PAGES)for(int page=2;page<=pages;page++){
                    if(!valid.active())return null;results.add(probe.fetch(url+"&page="+page,token));
                }
                if(!valid.active())return null;
                MetadataCore.Search search=MetadataCore.search(query,results);
                if(search.state!=MetadataCore.SearchState.MATCH){
                    switch(search.state){
                        case NO_MATCH:
                            write(db,profile,k,now,"",null,false,"",0);return new Result("Nenhuma correspondência exata encontrada. Você pode vincular o ID correto.",null);
                        case AMBIGUOUS:db.delete("metadata","k=? AND profile=?",new String[]{k,profile});return new Result("Há mais de uma obra com esse título. Vincule o ID correto para evitar capas erradas.",null);
                        case TOO_BROAD:db.delete("metadata","k=? AND profile=?",new String[]{k,profile});return new Result("Busca muito ampla. Vincule o ID TMDB da obra correta.",null);
                        default:return failure(old,"Resposta incompleta do TMDB. Tente atualizar novamente.");
                    }
                }
                selected=search.item.getInt("id");
            }
            if(!valid.active())return null;
            if(old!=null&&old.matched&&!MetadataCore.sameProvider(old.providerId,selected)){
                db.delete("metadata","k=? AND profile=?",new String[]{k,profile});
                old=null;
            }
            String detailUrl="https://api.themoviedb.org/3/"+type+"/"+selected+"?append_to_response=videos,credits&language=";
            JSONObject details=probe.fetch(detailUrl+"pt-BR",token);
            if(MetadataHealth.confirmationLabel(details,query.tv,selected)==null)throw new ProviderFailure(MetadataHealth.State.SERVICE);
            String path=MetadataCore.clean(details,"poster_path"),trailer=MetadataCore.officialTrailer(details);JSONObject fallback=null;byte[] poster=null;
            boolean partial=false;
            // Keep pt-BR first; request a single English fallback only when useful.
            if(valid.active()&&(MetadataCore.clean(details,"overview").isEmpty()||!MetadataCore.posterPath(path)||trailer.isEmpty())){
                try{JSONObject en=probe.fetch(detailUrl+"en-US",token);if(MetadataHealth.confirmationLabel(en,query.tv,selected)!=null){
                    fallback=en;if(!MetadataCore.posterPath(path))path=MetadataCore.clean(en,"poster_path");if(trailer.isEmpty())trailer=MetadataCore.officialTrailer(en);
                }else partial=true;}catch(Exception ignored){partial=true;if(ignored instanceof ProviderFailure&&((ProviderFailure)ignored).state==MetadataHealth.State.UNAUTHORIZED)authBlockedUntil.put(profile,SystemClock.elapsedRealtime()+60000);}
            }
            if(!valid.active())return null;
            if(MetadataCore.posterPath(path)){
                try{poster=posters.fetch(path);if(poster==null||poster.length==0||poster.length>MAX_POSTER) {poster=null;partial=true;}}
                catch(Exception ignored){partial=true;}
            }
            if(!valid.active())return null;
            String info=MetadataCore.description(details,query.tv,fallback);
            // A failed refresh must not erase a confirmed same-work cached cover or description.
            // Legacy rows have no ID and are never reused after a new selection.
            if(partial&&old!=null&&old.matched&&MetadataCore.sameProvider(old.providerId,selected))
                return old.result(true,"Atualização parcial; dados anteriores preservados. Tente novamente.");
            if(partial){
                // Keep a partial result short-lived, including a new valid cover.
                write(db,profile,k,now-(poster==null?DAY:DAY*7)+300000,info,poster,true,trailer,selected);
                return new Result(info,poster==null?null:BitmapFactory.decodeByteArray(poster,0,poster.length),trailer,false,"Alguns dados não puderam ser atualizados. Tente novamente.");
            }
            write(db,profile,k,now,info,poster,true,trailer,selected);
            return new Result(info,poster==null?null:BitmapFactory.decodeByteArray(poster,0,poster.length),trailer,false);
        }catch(Exception unavailable){
            if(!valid.active())return null;
            MetadataHealth.State state=unavailable instanceof ProviderFailure?((ProviderFailure)unavailable).state:unavailable instanceof IOException?MetadataHealth.State.OFFLINE:MetadataHealth.State.SERVICE;
            if(state==MetadataHealth.State.UNAUTHORIZED)authBlockedUntil.put(profile,SystemClock.elapsedRealtime()+60000);
            if(state==MetadataHealth.State.OFFLINE)offlineUntil=SystemClock.elapsedRealtime()+15000;
            return failure(selected>0&&old!=null&&!MetadataCore.sameProvider(old.providerId,selected)?null:old,state.message);
        }
    }
    private byte[] downloadPoster(String path)throws IOException{
        if(!MetadataCore.posterPath(path))return null;
        byte[] raw=request("https://image.tmdb.org/t/p/w342"+path,null,700000);
        BitmapFactory.Options opt=new BitmapFactory.Options();opt.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(raw,0,raw.length,opt);
        if(opt.outWidth<=0||opt.outHeight<=0||opt.outWidth>768||opt.outHeight>1152)return null;
        Bitmap image=BitmapFactory.decodeByteArray(raw,0,raw.length);
        if(image==null)return null;
        try{ByteArrayOutputStream out=new ByteArrayOutputStream();if(!image.compress(Bitmap.CompressFormat.JPEG,78,out)||out.size()>MAX_POSTER)return null;return out.toByteArray();}
        finally{image.recycle();}
    }
    private void write(SQLiteDatabase db,String profile,String k,long stamp,String info,byte[] poster,boolean matched,String trailer,int providerId){
        ContentValues values=new ContentValues();values.put("k",k);values.put("profile",profile);values.put("stamp",stamp);values.put("info",info);values.put("poster",poster);values.put("matched",matched?1:0);values.put("trailer",MetadataCore.trailerKey(trailer)?trailer:"");values.put("provider_id",providerId);
        db.insertWithOnConflict("metadata",null,values,SQLiteDatabase.CONFLICT_REPLACE);
        db.execSQL("DELETE FROM metadata WHERE k IN (SELECT k FROM metadata ORDER BY stamp DESC LIMIT -1 OFFSET "+LIMIT+")");
    }
    private JSONObject json(String url,String token)throws Exception{return new JSONObject(new String(request(url,token,1048576),StandardCharsets.UTF_8));}
    private byte[] request(String address,String token,int limit)throws IOException{
        // Only the provider's pinned HTTPS origins can receive requests. Never follow redirects.
        URL url=new URL(address);
        if(!"https".equals(url.getProtocol())||!(token==null?"image.tmdb.org".equals(url.getHost()):"api.themoviedb.org".equals(url.getHost())))throw new IOException("Origem inválida");
        if(SystemClock.elapsedRealtime()<blockedUntil)throw new ProviderFailure(MetadataHealth.State.RATE_LIMITED);
        long wait=350-(SystemClock.elapsedRealtime()-lastRequest);if(wait>0)SystemClock.sleep(wait);lastRequest=SystemClock.elapsedRealtime();
        HttpURLConnection c=(HttpURLConnection)url.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(6000);
        if(token!=null){c.setRequestProperty("Authorization","Bearer "+token);c.setRequestProperty("Accept","application/json");}
        try{int status=c.getResponseCode();MetadataHealth.State health=MetadataHealth.http(status);
            if(health==MetadataHealth.State.RATE_LIMITED)blockedUntil=SystemClock.elapsedRealtime()+MetadataHealth.retryMillis(c.getHeaderField("Retry-After"));
            if(health!=MetadataHealth.State.VERIFIED)throw new ProviderFailure(health);
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))!=-1){if(out.size()+n>limit)throw new IOException("Resposta grande");out.write(buffer,0,n);}return out.toByteArray();}
        }finally{c.disconnect();}
    }
}
