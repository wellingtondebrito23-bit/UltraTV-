package br.com.ultratv.nativeapp;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.*;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;
import java.io.IOException;

/** Isolated screen: at most two players; closes both on leaving. */
@UnstableApi
public final class MultiViewActivity extends Activity {
    private static final int BG=0xff080e18,CARD=0xff172638,TEXT=0xfff1f7fb,ACCENT=0xff66e0d1;
    static final String[] URL={"source_a","source_b"},NAME={"name_a","name_b"},FORMAT={"format_a","format_b"};
    private final ExoPlayer[] players=new ExoPlayer[2];
    private final PlayerView[] videos=new PlayerView[2];
    private final TextView[] statuses=new TextView[2];
    private final Button[] audioButtons=new Button[2],playButtons=new Button[2];
    private final boolean[] frames=new boolean[2];
    private final String[] urls=new String[2],names=new String[2],formats=new String[2];
    private boolean qa=false,active=false,hasFocus=false;private int sound=0;private String profileId;
    private AudioManager audioManager;
    private final AudioManager.OnAudioFocusChangeListener focusChange=change->runOnUiThread(()->{
        if(change==AudioManager.AUDIOFOCUS_GAIN){hasFocus=true;applyAudio();}
        else{hasFocus=false;applyAudio();if(change==AudioManager.AUDIOFOCUS_LOSS||change==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)for(ExoPlayer p:players)if(p!=null)p.pause();}
    });
    private int px(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private boolean testEnabled(){return (getApplicationInfo().flags&android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0;}
    private boolean allowed(String url){
        return qa?("asset:///media/qa.mp4".equals(url)||"asset:///media/hls/master.m3u8".equals(url)):LibraryCore.permitted(url,false);
    }
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);Intent i=getIntent();qa=i.getBooleanExtra("synthetic",false)&&testEnabled();
        for(int k=0;k<2;k++){urls[k]=i.getStringExtra(URL[k]);names[k]=i.getStringExtra(NAME[k]);formats[k]=i.getStringExtra(FORMAT[k]);}
        if(!allowed(urls[0])||!allowed(urls[1])||urls[0].equals(urls[1])){finish();return;}
        if(!qa&&!profileAllowsPair()){finish();return;}
        audioManager=(AudioManager)getSystemService(AUDIO_SERVICE);build();
    }
    private boolean profileAllowsPair(){
        try{
            ProfileCore.State state=new SecureLibrary(this).readProfiles();
            if(profileId!=null&&!profileId.equals(state.active))return false;
            java.util.List<LibraryCore.Entry> rows=new SecureLibrary(this,state.active).read();LibraryCore.Entry a=null,b=null;
            for(LibraryCore.Entry entry:rows){if(entry.url.equals(urls[0]))a=entry;if(entry.url.equals(urls[1]))b=entry;}
            if(!MultiViewCore.valid(a,b,rows))return false;
            profileId=state.active;return true;
        }catch(Exception e){return false;}
    }
    private GradientDrawable shape(int color,int stroke,int width){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(px(10));if(width>0)d.setStroke(px(width),stroke);return d;
    }
    private TextView text(String value,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;
    }
    private Button button(String title,Runnable action){
        Button b=new Button(this);b.setAllCaps(false);b.setText(title);b.setTextColor(TEXT);b.setFocusable(true);b.setMinHeight(px(46));StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused},shape(CARD,ACCENT,3));states.addState(new int[]{android.R.attr.state_selected},shape(0xff183b40,ACCENT,1));states.addState(new int[]{},shape(CARD,0xff334356,1));b.setBackground(states);b.setOnClickListener(v->action.run());return b;
    }
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private void build(){
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(BG);root.setPadding(px(10),px(8),px(10),px(8));root.setKeepScreenOn(true);
        root.setOnApplyWindowInsetsListener((v,insets)->{v.setPadding(px(10)+insets.getSystemWindowInsetLeft(),px(8)+insets.getSystemWindowInsetTop(),px(10)+insets.getSystemWindowInsetRight(),px(8)+insets.getSystemWindowInsetBottom());return insets;});
        setContentView(root);LinearLayout heading=row();heading.addView(text("UltraTV • Multitelas",22,ACCENT,true),new LinearLayout.LayoutParams(0,-2,1));heading.addView(button("Fechar multitelas",this::finish));root.addView(heading);
        LinearLayout screens=new LinearLayout(this);boolean wide=getResources().getConfiguration().screenWidthDp>getResources().getConfiguration().screenHeightDp;
        screens.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);root.addView(screens,new LinearLayout.LayoutParams(-1,0,1));
        for(int k=0;k<2;k++){
            final int index=k;LinearLayout pane=new LinearLayout(this);pane.setOrientation(LinearLayout.VERTICAL);pane.setBackground(shape(0xff111c29,0xff334356,1));pane.setPadding(px(6),px(6),px(6),px(6));
            LinearLayout.LayoutParams lp=wide?new LinearLayout.LayoutParams(0,-1,1):new LinearLayout.LayoutParams(-1,0,1);lp.setMargins(px(3),px(3),px(3),px(3));screens.addView(pane,lp);
            TextView label=text((k==0?"A • ":"B • ")+(names[k]==null?"Canal":LibraryCore.truncate(names[k],200)),17,TEXT,true);label.setMaxLines(1);label.setEllipsize(android.text.TextUtils.TruncateAt.END);pane.addView(label);
            videos[k]=new PlayerView(this);videos[k].setUseController(false);videos[k].setBackgroundColor(Color.BLACK);pane.addView(videos[k],new LinearLayout.LayoutParams(-1,0,1));
            statuses[k]=text("Aguardando",13,TEXT,false);pane.addView(statuses[k]);
            LinearLayout controls=row();
            audioButtons[k]=button(k==0?"Som A":"Som B",()->{sound=index;requestAudio();applyAudio();});
            playButtons[k]=button("Pausar",()->{ExoPlayer p=players[index];if(p!=null){if(p.getPlayWhenReady())p.pause();else{requestAudio();p.play();}}});
            controls.addView(audioButtons[k],new LinearLayout.LayoutParams(0,-2,1));controls.addView(playButtons[k],new LinearLayout.LayoutParams(0,-2,1));controls.addView(button("Reconectar",()->start(index)),new LinearLayout.LayoutParams(0,-2,1));pane.addView(controls);
        }
        applyAudio();audioButtons[0].requestFocus();
    }
    private void requestAudio(){
        if(audioManager!=null&&!hasFocus)hasFocus=audioManager.requestAudioFocus(focusChange,AudioManager.STREAM_MUSIC,AudioManager.AUDIOFOCUS_GAIN)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }
    private void applyAudio(){
        for(int k=0;k<2;k++){if(players[k]!=null)players[k].setVolume(hasFocus&&sound==k?1f:0f);if(audioButtons[k]!=null)audioButtons[k].setSelected(sound==k);}
    }
    private void release(int k){ExoPlayer p=players[k];players[k]=null;frames[k]=false;if(videos[k]!=null)videos[k].setPlayer(null);if(p!=null)p.release();}
    private void start(int k){
        if(!active||videos[k]==null)return;release(k);
        try{
            DefaultHttpDataSource.Factory http=new DefaultHttpDataSource.Factory().setUserAgent("UltraTV-Android/0.75").setAllowCrossProtocolRedirects(false).setConnectTimeoutMs(10000).setReadTimeoutMs(15000);
            DefaultDataSource.Factory base=new DefaultDataSource.Factory(this,http);
            ResolvingDataSource.Factory secure=new ResolvingDataSource.Factory(base,spec->{
                String u=spec.uri.toString();
                if(qa&&(u.startsWith("asset:///media/")&&!u.contains("..")))return spec;
                if(!LibraryCore.permitted(u,false))throw new IOException("Segmento não autorizado.");return spec;
            });
            PlaybackPolicy policy=PlaybackTuning.policy(this,true);
            ExoPlayer p=new ExoPlayer.Builder(this).setLoadControl(PlaybackTuning.load(policy)).setMediaSourceFactory(new DefaultMediaSourceFactory(secure)).build();players[k]=p;
            p.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),false);
            PlaybackTuning.apply(p,policy);videos[k].setPlayer(p);
            p.addListener(new Player.Listener(){
                @Override public void onRenderedFirstFrame(){if(players[k]==p)frames[k]=true;}
                @Override public void onPlaybackStateChanged(int state){
                    if(players[k]!=p)return;
                    statuses[k].setText(state==Player.STATE_BUFFERING?"Carregando":state==Player.STATE_READY?(p.getPlayWhenReady()?"Reproduzindo":"Pausado"):state==Player.STATE_ENDED?"Encerrado":"Aguardando");
                }
                @Override public void onPlayWhenReadyChanged(boolean play,int reason){if(players[k]==p)playButtons[k].setText(play?"Pausar":"Reproduzir");}
                @Override public void onPlayerError(PlaybackException error){if(players[k]==p){statuses[k].setText("Fonte ou decodificador indisponível. Feche ou reconecte.");videos[k].post(()->{if(players[k]==p)release(k);});}}
            });
            MediaItem.Builder item=new MediaItem.Builder().setUri(Uri.parse(urls[k]));
            String kind=formats[k]==null||formats[k].equals("auto")?LibraryCore.format(urls[k]):formats[k];
            if("hls".equals(kind))item.setMimeType(MimeTypes.APPLICATION_M3U8);if("dash".equals(kind))item.setMimeType(MimeTypes.APPLICATION_MPD);
            p.setMediaItem(item.build());if(qa)p.setRepeatMode(Player.REPEAT_MODE_ONE);
            applyAudio();p.prepare();p.play();statuses[k].setText("Carregando");
        }catch(Exception e){release(k);statuses[k].setText("Não foi possível abrir o canal.");}
    }
    @Override protected void onStart(){super.onStart();if(isFinishing()||videos[0]==null)return;if(!qa&&!profileAllowsPair()){finish();return;}active=true;requestAudio();start(0);start(1);}
    @Override protected void onStop(){active=false;for(int k=0;k<2;k++)release(k);if(audioManager!=null)audioManager.abandonAudioFocus(focusChange);hasFocus=false;super.onStop();}
    @Override protected void onDestroy(){for(int k=0;k<2;k++)release(k);super.onDestroy();}
    boolean qaBothPlaying(){return qa&&frames[0]&&frames[1]&&players[0]!=null&&players[1]!=null&&players[0].getCurrentPosition()>250&&players[1].getCurrentPosition()>250;}
    boolean qaOneAudioAtMost(){return players[0]!=null&&players[1]!=null&&(players[0].getVolume()==0f||players[1].getVolume()==0f);}
}
