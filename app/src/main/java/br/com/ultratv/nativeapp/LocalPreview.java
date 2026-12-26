package br.com.ultratv.nativeapp;

import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.*;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Explicitly selected local document only; no URL scraping, remote autoplay or audio. */
@UnstableApi
final class LocalPreview {
    static final long MAX_MS=20000;
    private final Context context;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private ExoPlayer player;
    private PlayerView view;
    private LinearLayout owner;
    private Runnable end;
    private boolean firstFrame;
    LocalPreview(Context c){context=c;prefs=c.getSharedPreferences("local_previews_v1",Context.MODE_PRIVATE);}
    static boolean allowed(Uri uri,String mime){
        return uri!=null&&"content".equals(uri.getScheme())&&uri.getAuthority()!=null&&!uri.getAuthority().isEmpty()
            &&uri.toString().length()<=4096&&Arrays.asList("video/mp4","video/webm","video/x-matroska").contains(mime);
    }
    static boolean permittedData(Uri selected,Uri actual){return selected!=null&&selected.equals(actual)&&"content".equals(actual.getScheme());}
    private String key(String profile,MetadataCore.Query q){
        try{byte[] bytes=MessageDigest.getInstance("SHA-256").digest((profile+"\n"+q.key()).getBytes(StandardCharsets.UTF_8));StringBuilder h=new StringBuilder("clip.");for(byte b:bytes)h.append(String.format(Locale.ROOT,"%02x",b&255));return h.toString();}
        catch(Exception impossible){throw new IllegalStateException(impossible);}
    }
    boolean auto(String profile){return prefs.getBoolean("auto."+profile,true);}
    void setAuto(String profile,boolean enabled){prefs.edit().putBoolean("auto."+profile,enabled).apply();if(!enabled)stop();}
    Uri get(String profile,MetadataCore.Query q){
        String raw=prefs.getString(key(profile,q),"");return raw.isEmpty()?null:Uri.parse(raw);
    }
    boolean save(String profile,MetadataCore.Query q,Uri uri,int flags){
        if(q.title.isEmpty()||uri==null||(flags&Intent.FLAG_GRANT_READ_URI_PERMISSION)==0)return false;
        try{
            if(!allowed(uri,context.getContentResolver().getType(uri)))return false;
            String k=key(profile,q),old=prefs.getString(k,"");
            int count=0;for(String item:prefs.getAll().keySet())if(item.startsWith("clip."))count++;if(old.isEmpty()&&count>=512)return false;
            context.getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if(!prefs.edit().putString(k,uri.toString()).commit())return false;
            if(!old.isEmpty()&&!old.equals(uri.toString()))releaseUnused(old);
            return true;
        }catch(Exception e){return false;}
    }
    void remove(String profile,MetadataCore.Query q){stop();String k=key(profile,q),old=prefs.getString(k,"");if(prefs.edit().remove(k).commit()&&!old.isEmpty())releaseUnused(old);}
    private void releaseUnused(String value){
        if(prefs.getAll().containsValue(value))return;
        try{context.getContentResolver().releasePersistableUriPermission(Uri.parse(value),Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}
    }
    void stop(){
        if(end!=null){handler.removeCallbacks(end);end=null;}
        ExoPlayer previous=player;player=null;
        if(view!=null){view.setPlayer(null);if(view.getParent() instanceof ViewGroup)((ViewGroup)view.getParent()).removeView(view);view=null;}
        owner=null;firstFrame=false;if(previous!=null)previous.release();
    }
    boolean owns(LinearLayout host){return owner==host;}
    boolean qaHasMutedFrame(){return firstFrame&&player!=null&&player.getVolume()==0&&!player.getCurrentTracks().isTypeSelected(C.TRACK_TYPE_AUDIO);}
    void play(LinearLayout host,Uri uri,int height,TextView status){
        if(!host.isAttachedToWindow()||!host.getGlobalVisibleRect(new android.graphics.Rect()))return;
        stop();
        try{
            if(!allowed(uri,context.getContentResolver().getType(uri)))throw new IOException("Documento indisponível");
            // Resolve only the EXACT chosen document. A disguised playlist cannot fetch other data.
            ResolvingDataSource.Factory source=new ResolvingDataSource.Factory(new DefaultDataSource.Factory(context),spec->{
                if(!permittedData(uri,spec.uri))throw new IOException("Endereço não autorizado para prévia");return spec;
            });
            owner=host;view=new PlayerView(context);view.setUseController(false);view.setFocusable(false);
            view.setBackgroundColor(android.graphics.Color.BLACK);view.setContentDescription("Prévia local sem som");
            host.addView(view,0,new LinearLayout.LayoutParams(-1,height));
            player=new ExoPlayer.Builder(context).setMediaSourceFactory(new DefaultMediaSourceFactory(source)).build();
            final ExoPlayer active=player;
            active.setVolume(0);active.setTrackSelectionParameters(active.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO,true).setTrackTypeDisabled(C.TRACK_TYPE_TEXT,true).setMaxVideoSize(1280,720).build());
            view.setPlayer(active);
            active.addListener(new Player.Listener(){
                @Override public void onRenderedFirstFrame(){if(player==active){firstFrame=true;status.setText("Prévia local • sem som");}}
                @Override public void onPlaybackStateChanged(int state){if(player==active&&state==Player.STATE_ENDED){stop();status.setText("Prévia concluída");}}
                @Override public void onPlayerError(PlaybackException err){if(player==active){stop();status.setText("Prévia indisponível. Escolha outro arquivo de vídeo.");}}
            });
            status.setText("Abrindo prévia local…");active.setMediaItem(MediaItem.fromUri(uri));active.prepare();active.play();
            end=()->{if(player==active){stop();status.setText("Prévia concluída");}};handler.postDelayed(end,MAX_MS);
        }catch(Exception e){stop();status.setText("Prévia indisponível. Confira a permissão do arquivo.");}
    }
}
