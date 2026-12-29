package br.com.ultratv.nativeapp;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.*;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

@UnstableApi
public class MainActivity extends Activity {
    private static final int BG=0xff080e18, CARD=0xff172638, TEXT=0xfff1f7fb, MUTED=0xffa4b8ca, ACCENT=0xff79c6ff;
    private static final int PICK=71,BACKUP_EXPORT=72,BACKUP_IMPORT=73,GUIDE_PICK=74,LARGE_PICK=75,ART_PICK=76,OFFICIAL_PICK=77,BULK_PICK=78,PREVIEW_PICK=79;
    private int bulkOffset=0,bulkGeneration=0,bulkRevision=0;
    private LibraryCore.Entry bulkNextCandidate,bulkNextOwner;
    private int bulkNextRevision=-1;
    private String bulkGroup=null,bulkReturnFocus=null,bulkPendingFocus=null;
    private final ExecutorService bulkWorker=Executors.newSingleThreadExecutor();
    private char[] pendingBackupPass;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private TitleMetadata metadata;
    private LocalPreview localPreview;
    private String previewPickerProfile;
    private MetadataCore.Query previewPickerQuery;
    private View previewPickerOwner;
    private boolean introHandled=false,introAutoExecuted=false;
    private volatile boolean metadataForeground=false;
    // Reserve four slots for foreground details/settings, keeping a single rate-limited worker.
    private final LinkedBlockingDeque<Runnable> metadataQueue=new LinkedBlockingDeque<>(48);
    private final ThreadPoolExecutor metadataWorker=new ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,metadataQueue,new ThreadPoolExecutor.AbortPolicy());
    private void enqueueMetadata(Runnable task,boolean priority){
        if(metadataWorker.isShutdown())throw new RejectedExecutionException();
        if(!priority){
            if(metadataQueue.remainingCapacity()<=4)throw new RejectedExecutionException();
            metadataWorker.execute(task);return;
        }
        metadataWorker.prestartCoreThread();
        if(!metadataQueue.offerFirst(task))throw new RejectedExecutionException();
        if(metadataWorker.isShutdown()&&metadataQueue.remove(task))throw new RejectedExecutionException();
    }
    private void enqueueMetadata(Runnable task){enqueueMetadata(task,true);}
    private final ExecutorService artworkWorker=new ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<Runnable>(32),new ThreadPoolExecutor.DiscardOldestPolicy());
    private final android.util.LruCache<String,android.graphics.Bitmap> artworkThumbs=new android.util.LruCache<String,android.graphics.Bitmap>(4*1024*1024){
        @Override protected int sizeOf(String key,android.graphics.Bitmap b){return b.getAllocationByteCount();}
    };
    private interface ThumbSink{void accept(android.graphics.Bitmap bitmap);}
    private void requestArtworkThumb(String id,int size,View bound,ThumbSink sink){
        SecureLibrary target=store;String profile=profileState.active;
        if(id==null||target==null||!target.hasArtwork(id))return;
        String key=profile+"|"+id+"|"+size;android.graphics.Bitmap cached=artworkThumbs.get(key);
        if(cached!=null){sink.accept(cached);return;}
        bound.post(()->{
            if(isDestroyed()||store!=target||!profile.equals(profileState.active)||!bound.isAttachedToWindow()||artworkWorker.isShutdown())return;
            artworkWorker.submit(()->{
                android.graphics.Bitmap bitmap=null;try{bitmap=PosterDecoder.preview(target.readArtwork(id),size);}catch(Exception ignored){}
                android.graphics.Bitmap result=bitmap;if(result==null)return;
                runOnUiThread(()->{
                    if(isDestroyed()||store!=target||!profile.equals(profileState.active)||!bound.isAttachedToWindow()){result.recycle();return;}
                    artworkThumbs.put(key,result);sink.accept(result);
                });
            });
        });
    }
    private ArtworkPending artworkPending;
    private String syncOrigin="",syncCode="";
    private final LinkedHashMap<String,Long> knownSync=new LinkedHashMap<>();
    private void clearSync(){syncCode="";syncOrigin="";knownSync.clear();}
    private void markSync(String key,long revision){if(knownSync.size()>=32&&!knownSync.containsKey(key))knownSync.remove(knownSync.keySet().iterator().next());knownSync.put(key,revision);}

    private static final class ArtworkPending{
        final String id,profile,synopsis;
        ArtworkPending(String id,String profile,String synopsis){this.id=id;this.profile=profile;this.synopsis=synopsis;}
    }

    private final ArrayList<LibraryCore.Entry> entries=new ArrayList<>();
    private CatalogIndex cachedCatalog;
    private String catalogGroup=null;private boolean catalogFavoritesFirst=true;
    private SeriesCore.Key selectedSeries=null;private int selectedSeason=0;private LibraryCore.Entry selectedTitle=null;
    // Focus anchors are local objects, never persisted or exposed as stream URLs.
    private Object requestedCatalogFocus;
    private int titleParentLimit=80,seriesParentLimit=80;
    private static final class FocusAnchor {
        final String role;final Object item;
        FocusAnchor(String role,Object item){this.role=role;this.item=item;}
        @Override public boolean equals(Object o){return o instanceof FocusAnchor&&role.equals(((FocusAnchor)o).role)&&Objects.equals(item,((FocusAnchor)o).item);}
        @Override public int hashCode(){return Objects.hash(role,item);}
    }
    private Button anchor(Button b,Object key){b.setTag(key);return b;}
    private boolean inCatalog(View v){while(v!=null){if(v==catalog)return true;android.view.ViewParent parent=v.getParent();v=parent instanceof View?(View)parent:null;}return false;}
    private boolean restoreCatalogFocus(Object key){
        if(!isTv||key==null||fullscreen||pipMode||catalog==null)return false;
        View v=catalog.findViewWithTag(key);
        if(v==null||!v.isShown()||!v.isFocusable()||!v.isEnabled()||!v.requestFocus())return false;
        v.post(()->{if(v.isAttachedToWindow()&&v.isFocused())v.requestRectangleOnScreen(new android.graphics.Rect(0,0,v.getWidth(),v.getHeight()));});
        return true;
    }
    private CatalogIndex index(){if(cachedCatalog==null)cachedCatalog=new CatalogIndex(OnDemandCore.visible(entries));return cachedCatalog;}
    private void invalidateCatalog(){cachedCatalog=null;}

    private SecureLibrary store,profileMetaStore;
    private ProfileCore.State profileState=ProfileCore.initial();
    private boolean profilesReadable=true,switchingProfile=false;
    private String pendingPickerProfile=null;
    private AlertDialog offeredCatalogImport;
    private String largeCategory=null,largeQuery=null;private boolean largeAllowHttp=false;
    private TextView profileName;
    private GuideCore.Guide guide=GuideCore.empty();
    private final Map<TextView,LibraryCore.Entry> guideLabels=new LinkedHashMap<>();
    private TextView liveGuideInfo;
    private Button groupButton,sortButton;
    private String liveGroup=null, lastGuideUrl=null;
    private final Map<LibraryCore.Entry,List<LibraryCore.Entry>> shownSources=new IdentityHashMap<>();
    private List<LibraryCore.Entry> pendingOfficial=Collections.emptyList();
    private long lastAutoTick=0;
    private android.content.SharedPreferences refreshPrefs(){return getSharedPreferences("official-refresh-v1",MODE_PRIVATE);}
    private String refreshKey(String k){return k+":"+profileState.active;}
    private boolean refreshEnabled(){return refreshPrefs().getBoolean(refreshKey("enabled"),false);}
    private boolean canRefresh(){return profilesReadable&&writable&&!switchingProfile&&ProfileCore.mayManageSources(profileState);}

    private boolean liveFavoritesFirst=true;
    private String liveView="Todos";
    private boolean historyRecorded=false;
    private long lastGuideTick=0;
    private boolean writable=true, busy=false, isTv=false, activeStarted=false, frameRendered=false, endedHandled=false;
    private volatile boolean allowHttpForCurrent=false, qaMode=false;
    private int retry=0, generation=0, retryToken=0, visibleLimit=80;
    private long startPosition=0, lastSaved=-1;
    private final RecoveryCore.Watch recoveryWatch=new RecoveryCore.Watch(0,0);
    private RecoveryCore.Issue recoveryIssue=RecoveryCore.Issue.NONE;
    private int recoveryCount=0;
    private boolean retryScheduled=false, waitingNetwork=false, foreground=false, fullscreen=false;
    private String filter=OnDemandCore.HOME,agendaMode="Todos";
    private LibraryCore.Entry current=null;
    private ExoPlayer player;
    private android.media.session.MediaSession tvSession;
    private PlaybackPolicy activePolicy;private int lastPlayerError=0,rebufferCount=0;private boolean wasBuffering=false;
    private PlayerView video;
    private FrameLayout videoStage;
    private LinearLayout playerChrome;
    private TextView gestureIndicator;
    private Button liveEdgeAction,channelUpAction,channelDownAction,quickAudio,quickCaptions;
    private float originalBrightness=-1f;
    private boolean brightnessChanged=false;
    private long playbackOpenedAt=0,firstFrameMs=-1,estimatedBandwidth=-1;
    private int droppedFrames=0;
    private final Runnable hideGesture=()->{if(gestureIndicator!=null)gestureIndicator.setVisibility(View.GONE);};
    private LinearLayout radioPanel;private Button radioToggle;
    private final List<View> videoActions=new ArrayList<>();
    private LinearLayout outer, root, catalog, playerBox, filters, primaryNav, workspace, libraryPane, resumePanel;
    private View navScroll, playerControls;
    private final List<Button> primaryTabs=new ArrayList<>();private int navColumns=0,homeImportedInsertAt=0;
    private boolean pipMode=false, vodLandscape=false, qaTvCinema=false;
    private int previousOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
    private TextView playerStatus;
    private Button fullAction,pipAction,nextAction,skipIntroAction,previousAction,cancelNextAction,otherSourcesAction,favoritesShortcut;
    private Runnable nextCountdown;
    private boolean countdownActive=false;
    private int columns(){int w=getResources().getConfiguration().screenWidthDp;return isTv?Math.max(3,Math.min(6,w/190)):Math.max(2,Math.min(5,w/155));}
    private boolean vodEntry(LibraryCore.Entry e){return OpenCatalog.landscape(e);}
    private boolean posterSection(){return Arrays.asList(OnDemandCore.HOME,"Filmes","Séries","Infantil","Animes","Doramas","Favoritos","Continuar").contains(filter)&&selectedTitle==null&&selectedSeries==null;}
    private int posterWidth(){int width=getResources().getConfiguration().screenWidthDp-2*edgePadding();return Math.max(74,(width/columns())-18);}
    private int posterHeight(){return Math.min(isTv?255:220,Math.round(posterWidth()*1.35f));}
    private void posterDrawable(Button b,android.graphics.drawable.Drawable d,int w,int h){d.setBounds(0,0,px(w),px(h));b.setCompoundDrawablePadding(px(7));b.setCompoundDrawables(null,d,null,null);}
    private void defaultPoster(Button b,LibraryCore.Entry e,int w,int h){
        int art=OpenCatalog.illustration(e);
        if(art>=0){
            try(java.io.InputStream in=getAssets().open("posters/poster-"+art+".jpg")){
                android.graphics.Bitmap bmp=android.graphics.BitmapFactory.decodeStream(in);
                if(bmp!=null){posterDrawable(b,new android.graphics.drawable.BitmapDrawable(getResources(),bmp),w,h);return;}
            }catch(Exception ignored){}
        }
        int shade=e!=null&&"Animes".equals(e.category)?0xff263c58:e!=null&&"Infantil".equals(e.category)?0xff1b4b48:0xff172c46;
        android.graphics.drawable.Drawable d=new android.graphics.drawable.Drawable(){
            private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override public void draw(android.graphics.Canvas c){
                android.graphics.RectF r=new android.graphics.RectF(getBounds());paint.setShader(new android.graphics.LinearGradient(r.left,r.top,r.right,r.bottom,new int[]{shade,0xff0b1421},null,android.graphics.Shader.TileMode.CLAMP));
                c.drawRoundRect(r,px(7),px(7),paint);paint.setShader(null);
                float rad=Math.min(r.width(),r.height())*.16f,cx=r.centerX(),cy=r.centerY();paint.setColor(0xff385671);paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setStrokeWidth(px(1));c.drawCircle(cx,cy,rad,paint);
                paint.setStyle(android.graphics.Paint.Style.FILL);paint.setColor(ACCENT);android.graphics.Path play=new android.graphics.Path();play.moveTo(cx-rad*.27f,cy-rad*.45f);play.lineTo(cx+rad*.48f,cy);play.lineTo(cx-rad*.27f,cy+rad*.45f);play.close();c.drawPath(play,paint);
            }
            @Override public void setAlpha(int a){paint.setAlpha(a);}
            @Override public void setColorFilter(android.graphics.ColorFilter f){paint.setColorFilter(f);}
            @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
        };posterDrawable(b,d,w,h);
    }
    private Button posterButton(String name,Runnable open,LibraryCore.Entry e,String artId){
        Button b=button(name,open);b.setAllCaps(false);b.setMaxLines(3);b.setEllipsize(TextUtils.TruncateAt.END);b.setGravity(Gravity.CENTER);b.setTextSize(isTv?16:13);b.setPadding(px(5),px(7),px(5),px(8));b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        int split=name.indexOf('\n');if(split>=0){android.text.SpannableString label=new android.text.SpannableString(name);label.setSpan(new android.text.style.RelativeSizeSpan(.84f),split+1,name.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);label.setSpan(new android.text.style.ForegroundColorSpan(MUTED),split+1,name.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);b.setText(label);}
        b.setContentDescription(name.replace('\n',' ') +(e!=null&&!e.group.isEmpty()?" • "+e.group:""));
        int w=posterWidth(),h=posterHeight();defaultPoster(b,e,w,h);attachPoster(b,artId,w,h);
        if(e!=null&&OpenCatalog.work(e)==null&&!store.hasArtwork(artId)){
            SeriesCore.Episode ep=SeriesCore.parse(e);
            requestMetadata(b,entryMetadataQuery(e),r->{if(r.poster!=null)posterDrawable(b,new android.graphics.drawable.BitmapDrawable(getResources(),r.poster),w,h);},false);
        }return b;
    }
    private void appendPosterButtons(List<Button> cards){
        int cols=columns();for(int i=0;i<cards.size();i+=cols){LinearLayout line=horizontal();line.setGravity(Gravity.TOP);catalog.addView(line,new LinearLayout.LayoutParams(-1,-2));for(int k=0;k<cols;k++){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,px(posterHeight()+(isTv?76:68)),1);lp.setMargins(px(3),px(3),px(3),px(3));if(i+k<cards.size())line.addView(cards.get(i+k),lp);else{View space=new View(this);line.addView(space,lp);}}}
    }
    private void updateVodControls(){
        if(playerControls==null||playerChrome==null)return;
        refreshIntro();boolean enabled=player!=null&&!pipMode;
        boolean show=enabled&&(!fullscreen||radio()||countdownActive||qaMode||video.isControllerFullyVisible()||recoveryIssue!=RecoveryCore.Issue.NONE||(isTv&&playerChrome.hasFocus()));
        playerChrome.setVisibility(show?View.VISIBLE:View.GONE);
        playerControls.setVisibility(show?View.VISIBLE:View.GONE);
    }
    private void placeCinemaChrome(boolean overlay){
        ViewGroup parent=(ViewGroup)playerChrome.getParent();ViewGroup target=overlay?videoStage:playerBox;
        if(parent!=target){if(parent!=null)parent.removeView(playerChrome);if(overlay)videoStage.addView(playerChrome,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));else playerBox.addView(playerChrome,0,new LinearLayout.LayoutParams(-1,-2));}
        playerChrome.setBackgroundColor(overlay?0xd9080e18:Color.TRANSPARENT);
        playerChrome.setPadding(px(overlay?8:0),px(overlay?5:0),px(overlay?8:0),0);
    }
    private void gestureNotice(String value){
        if(gestureIndicator==null)return;gestureIndicator.setText(value);gestureIndicator.setVisibility(View.VISIBLE);handler.removeCallbacks(hideGesture);handler.postDelayed(hideGesture,1000);
    }
    private boolean canGesture(){android.view.accessibility.AccessibilityManager a=(android.view.accessibility.AccessibilityManager)getSystemService(ACCESSIBILITY_SERVICE);return !isTv&&fullscreen&&!pipMode&&player!=null&&!radio()&&PlayerExperience.gestures(this,profileState.active)&&(a==null||!a.isTouchExplorationEnabled());}
    private void seekGesture(long delta){if(player!=null&&!player.isCurrentMediaItemLive()&&player.isCurrentMediaItemSeekable()&&player.getDuration()>0){cancelNext(false);player.seekTo(PlayerExperienceCore.seek(player.getCurrentPosition(),player.getDuration(),delta));gestureNotice(delta>0?"+10 s":"−10 s");}}
    private void installGestures(){
        final android.media.AudioManager audio=(android.media.AudioManager)getSystemService(AUDIO_SERVICE);
        GestureDetector detector=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            float startY,startX,initial;boolean vertical;
            @Override public boolean onDown(MotionEvent e){startY=e.getY();startX=e.getX();vertical=false;initial=0;return true;}
            @Override public boolean onSingleTapConfirmed(MotionEvent e){if(video.isControllerFullyVisible())video.hideController();else video.showController();return true;}
            @Override public boolean onDoubleTap(MotionEvent e){seekGesture(e.getX()<video.getWidth()/2f?-10000:10000);return true;}
            @Override public boolean onScroll(MotionEvent a,MotionEvent b,float dx,float dy){
                if(a==null||b==null||!canGesture())return false;
                float delta=startY-b.getY();if(!vertical){
                    if(Math.abs(delta)<px(18)||Math.abs(delta)<Math.abs(b.getX()-startX)*1.3f)return true;
                    vertical=true;
                    if(startX<video.getWidth()/2f){android.view.WindowManager.LayoutParams lp=getWindow().getAttributes();if(!brightnessChanged){originalBrightness=lp.screenBrightness;brightnessChanged=true;}initial=lp.screenBrightness<0?.5f:lp.screenBrightness;}
                    else if(audio!=null){int max=audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);initial=max>0?audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)/(float)max:0;}
                }
                float proportion=PlayerExperienceCore.adjusted(initial,delta,Math.max(1,video.getHeight()*.65f),startX<video.getWidth()/2f?.05f:0f);
                if(startX<video.getWidth()/2f){android.view.WindowManager.LayoutParams lp=getWindow().getAttributes();lp.screenBrightness=proportion;getWindow().setAttributes(lp);gestureNotice("Brilho • "+Math.round(proportion*100)+"%");}
                else if(audio!=null){try{int max=audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC,Math.round(proportion*max),0);gestureNotice("Volume • "+Math.round(proportion*100)+"%");}catch(SecurityException ignored){}}
                return true;
            }
        });
        video.setOnTouchListener((v,e)->{if(!canGesture())return false;detector.onTouchEvent(e);return true;});
    }
    private void restoreBrightness(){if(brightnessChanged){android.view.WindowManager.LayoutParams lp=getWindow().getAttributes();lp.screenBrightness=originalBrightness;getWindow().setAttributes(lp);brightnessChanged=false;}handler.removeCallbacks(hideGesture);hideGesture.run();}
    private boolean channelPlayback(){return !qaMode&&current!=null&&LibraryCore.live(current)&&!radio();}
    private void channelStep(int delta){
        if(!channelPlayback())return;List<LibraryCore.Entry> eligible=new ArrayList<>();
        for(LibraryCore.Entry e:entries)if(LibraryCore.live(e)&&!"Rádios".equals(e.category)&&(!profileState.restricted()||LibraryCore.permitted(e.url,false)))eligible.add(e);
        List<ChannelGroupCore.Group> groups=ChannelGroupCore.group(eligible);
        if(groups.size()<2){message("Nenhum outro canal disponível.");return;}
        for(int i=0;i<groups.size();i++)if(groups.get(i).sources.contains(current)){ChannelGroupCore.Group next=groups.get((i+delta+groups.size())%groups.size());if(next.sources.size()>1)sourceChoice(next.sources,"Escolher canal",this::openEntry);else choose(next.first,0);return;}
    }
    private void returnToLive(){if(player!=null&&channelPlayback()&&player.isCurrentMediaItemLive()&&player.isCurrentMediaItemSeekable()){player.seekToDefaultPosition();player.play();message("Ao vivo");}else message("Esta transmissão não disponibiliza controle da janela ao vivo.");}
    private void updateLiveActions(){if(liveEdgeAction==null)return;boolean live=channelPlayback();channelUpAction.setVisibility(live?View.VISIBLE:View.GONE);channelDownAction.setVisibility(live?View.VISIBLE:View.GONE);liveEdgeAction.setVisibility(live&&player!=null&&player.isCurrentMediaItemLive()&&player.isCurrentMediaItemSeekable()?View.VISIBLE:View.GONE);}

    private void cancelNext(boolean announce){if(nextCountdown!=null){handler.removeCallbacks(nextCountdown);nextCountdown=null;}boolean was=countdownActive;countdownActive=false;if(cancelNextAction!=null)cancelNextAction.setVisibility(View.GONE);if(announce&&was)message("Próximo episódio cancelado.");if(video!=null)updateVodControls();}
    private LibraryCore.Entry nextCandidate(){
        if(current==null||qaMode)return null;
        if(BulkCatalog.imported(current)&&bulkAvailable())return bulkNextOwner==current&&bulkNextRevision==bulkRevision?bulkNextCandidate:null;
        return LibraryCore.nextEpisode(current,OnDemandCore.visible(entries));
    }
    private void requestBulkNext(LibraryCore.Entry owner){
        if(qaMode||!BulkCatalog.imported(owner)||!bulkAvailable()||!SeriesCore.episodic(owner.category))return;
        final String p=profileState.active;final int rev=bulkRevision,g=generation;
        bulkWorker.execute(()->{
            LibraryCore.Entry found=null;try{found=BulkCatalog.nextEpisode(this,p,owner);}catch(Exception ignored){}
            final LibraryCore.Entry candidate=found;
            handler.post(()->{
                if(!bulkCurrent(p,rev)||generation!=g||current!=owner||player==null||qaMode)return;
                bulkNextOwner=owner;bulkNextRevision=rev;bulkNextCandidate=candidate;
                configurePlaybackUi();updateTvSession();
                if(candidate!=null&&endedHandled&&player.getPlaybackState()==Player.STATE_ENDED&&!countdownActive)scheduleNextEpisode();
            });
        });
    }
    private LibraryCore.Entry materializeBulk(LibraryCore.Entry chosen){
        if(!OnDemandCore.allowed(chosen)||!admin()||busy)return null;
        for(LibraryCore.Entry e:entries){if(e.url.equals(chosen.url)){
            if(!OnDemandCore.allowed(e)||!e.category.equals(chosen.category)){message("Fonte vinculada a outra categoria.");return null;}
            return e;
        }}
        if(entries.size()>=LibraryCore.MAX_ITEMS){message("Biblioteca de reprodução cheia. Remova fontes selecionadas que não utiliza.");return null;}
        entries.add(chosen);if(!persist()){entries.remove(chosen);return null;}invalidateCatalog();return chosen;
    }
    private void playNextCandidate(LibraryCore.Entry candidate){
        if(candidate==null)return;
        if(!entries.contains(candidate)){if(!BulkCatalog.imported(candidate)||!bulkAvailable())return;candidate=materializeBulk(candidate);}
        if(candidate!=null&&entries.contains(candidate))choose(candidate);
    }
    private void scheduleNextEpisode(){
        cancelNext(false);if(qaMode||current==null)return;LibraryCore.Entry candidate=nextCandidate();
        if(!PlayerExperienceCore.autoNext(PlayerExperience.autoNext(this,profileState.active),foreground,pipMode,player!=null&&player.getPlaybackState()==Player.STATE_ENDED,candidate!=null))return;
        int g=generation;LibraryCore.Entry finished=current;countdownActive=true;cancelNextAction.setVisibility(View.VISIBLE);video.showController();updateVodControls();
        nextCountdown=new Runnable(){int left=8;public void run(){
            if(!foreground||generation!=g||current!=finished||nextCandidate()!=candidate||!countdownActive||player==null||player.getPlaybackState()!=Player.STATE_ENDED){cancelNext(false);return;}
            if(left==0){cancelNext(false);playNextCandidate(candidate);return;}
            message("Próximo episódio em "+left+" s");left--;handler.postDelayed(this,1000);
        }};nextCountdown.run();
    }
    private boolean mobileLandscape(){return !isTv&&getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE;}
    private int edgePadding(){return isTv?18:10;}
    private void applyPadding(){if(outer!=null){outer.setPadding(fullscreen||pipMode?0:px(edgePadding()),fullscreen||pipMode?0:px(4),fullscreen||pipMode?0:px(edgePadding()),fullscreen||pipMode?0:px(4));outer.requestApplyInsets();}}
    private void immersive(){getWindow().getDecorView().setSystemUiVisibility(fullscreen?View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY:0);applyPadding();}
    private void setVodLandscape(boolean wanted){
        if(isTv||wanted==vodLandscape)return;
        vodLandscape=wanted;
        if(wanted){previousOrientation=getRequestedOrientation();fullscreen=true;setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);}
        else{fullscreen=false;setRequestedOrientation(previousOrientation);}
        immersive();
    }

    private View filterScroll;
    private ScrollView libraryScroll;
    private TextView title,status,total,sectionTitle;
    private LinearLayout sectionHead;
    private EditText search;
    private final String[] navLabels={"Início","Filmes","Séries","Desenhos","Animes","Doramas"};
    private final String[] navTargets={OnDemandCore.HOME,"Filmes","Séries","Infantil","Animes","Doramas"};

    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);metadata=new TitleMetadata(this);localPreview=new LocalPreview(this);
        isTv=(getResources().getConfiguration().uiMode&Configuration.UI_MODE_TYPE_MASK)==Configuration.UI_MODE_TYPE_TELEVISION;
        profileMetaStore=new SecureLibrary(this);store=profileMetaStore;
        try{profileState=profileMetaStore.readProfiles();}catch(Exception ex){profilesReadable=false;writable=false;}
        if(profilesReadable)try{
            store=new SecureLibrary(this,profileState.active);entries.addAll(store.read());
            if(!profileState.restricted())OpenCatalog.addMissing(entries);
            if(profileState.restricted())for(Iterator<LibraryCore.Entry> it=entries.iterator();it.hasNext();)if(!LibraryCore.permitted(it.next().url,false))it.remove();
        }catch(Exception ex){writable=false;entries.clear();}
        buildUi();
        if(!writable)message("Biblioteca cifrada indisponível. Alterações bloqueadas para preservar seus dados.");
        final SecureLibrary loadedStore=store;
        if(profilesReadable)worker.submit(()->{
            try{GuideCore.Guide cached=loadedStore.readGuide();runOnUiThread(()->{
                if(isFinishing()||isDestroyed()||store!=loadedStore)return;
                guide=cached;if(filter.equals("Agenda")&&!fullscreen&&!pipMode)render();else if(filter.equals("TV ao vivo")&&!fullscreen)refreshGuideLabels();
            });}catch(Exception ex){runOnUiThread(()->{if(!isDestroyed())message("Não foi possível abrir o guia local. Importe outro arquivo; sua biblioteca foi preservada.");});}
        });
        handler.postDelayed(heartbeat,2000);
        if(saved==null)handleSharedCatalog(getIntent());
        maybeInstallBundledCatalog();
    }
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);handleSharedCatalog(intent);}
    private void maybeInstallBundledCatalog(){
        if(!profilesReadable||!writable||!ProfileCore.OWNER.equals(profileState.active)||profileState.restricted()||busy||offeredCatalogImport!=null||BulkCatalog.bundledHandled(this))return;
        boolean present=false;try{String[] files=getAssets().list("ultracine-private");if(files!=null)for(String f:files)if("catalog.ucatalog".equals(f))present=true;}catch(IOException ignored){}
        if(!present)return;
        final String p=profileState.active;busy=true;bundledLoading=true;render();message("Preparando seu catálogo privado…");
        worker.execute(()->{try{
            BulkCatalog.Stats st;try(InputStream in=getAssets().open(BulkCatalog.BUNDLE_ASSET)){st=BulkCatalog.installBundled(this,p,in);}
            handler.post(()->{if(isDestroyed())return;busy=false;bundledLoading=false;if(st!=null){bulkRevision++;if(!fullscreen&&!pipMode)render();message("Catálogo privado pronto: "+st.titles+" títulos.");}else if(!fullscreen&&!pipMode)render();});
        }catch(Exception ex){handler.post(()->{if(isDestroyed())return;busy=false;bundledLoading=false;if(!fullscreen&&!pipMode)render();message("Não foi possível preparar o catálogo privado. Use a importação manual; seus dados anteriores foram preservados.");});}});
    }

    private float dp(float n){return n*getResources().getDisplayMetrics().density;}
    private int px(float n){return Math.round(dp(n));}
    private GradientDrawable shape(int color,int stroke,int width){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(11));if(width>0)d.setStroke(px(width),stroke);return d;}
    private TextView text(String value,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(value);t.setTextColor(color);t.setTextSize(isTv?size+2:size);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;
    }
    private Button button(String label,Runnable action){
        Button b=new Button(this);b.setText(label);b.setTextColor(TEXT);b.setAllCaps(false);b.setTextSize(isTv?17:13);b.setMinHeight(px(isTv?54:44));b.setMinimumWidth(0);b.setMinWidth(0);
        b.setPadding(px(isTv?12:8),px(5),px(isTv?12:8),px(5));b.setFocusable(true);
        StateListDrawable states=new StateListDrawable();states.addState(new int[]{android.R.attr.state_focused},shape(CARD,ACCENT,3));
        states.addState(new int[]{android.R.attr.state_pressed},shape(0xff244259,ACCENT,2));states.addState(new int[]{android.R.attr.state_selected},shape(0xff153249,ACCENT,2));states.addState(new int[]{},shape(CARD,0xff334356,1));b.setBackground(states);
        b.setOnClickListener(v->action.run());return b;
    }
    private void add(LinearLayout parent,View v){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);p.setMargins(px(3),px(3),px(3),px(3));parent.addView(v,p);}
    private LinearLayout horizontal(){LinearLayout v=new LinearLayout(this);v.setGravity(Gravity.CENTER_VERTICAL);v.setOrientation(LinearLayout.HORIZONTAL);return v;}
    private LinearLayout scrollingRow(LinearLayout parent){
        HorizontalScrollView s=new HorizontalScrollView(this);s.setHorizontalScrollBarEnabled(false);s.setFillViewport(false);LinearLayout row=horizontal();s.addView(row);parent.addView(s,new LinearLayout.LayoutParams(-1,-2));return row;
    }
    private GradientDrawable glass(int color,int stroke,int width,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(width>0)d.setStroke(px(width),stroke);return d;
    }
    private android.graphics.drawable.Drawable headerIcon(String name){
        return new android.graphics.drawable.Drawable(){
            final android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override public void draw(android.graphics.Canvas c){
                c.save();c.translate(getBounds().left,getBounds().top);c.scale(getBounds().width()/24f,getBounds().height()/24f);
                p.setColor(TEXT);p.setStyle(android.graphics.Paint.Style.STROKE);p.setStrokeWidth(1.8f);p.setStrokeCap(android.graphics.Paint.Cap.ROUND);p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                if(name.equals("Busca geral")){c.drawCircle(10.5f,10.5f,6.5f,p);c.drawLine(15.5f,15.5f,21f,21f,p);}
                else if(name.equals("Favoritos")){android.graphics.Path path=new android.graphics.Path();path.moveTo(6,3.5f);path.lineTo(18,3.5f);path.lineTo(18,21);path.lineTo(12,16.5f);path.lineTo(6,21);path.close();c.drawPath(path,p);}
                else{c.drawCircle(12,12,7,p);c.drawCircle(12,12,2.5f,p);for(int i=0;i<8;i++){double a=i*Math.PI/4;c.drawLine(12+(float)Math.cos(a)*7,12+(float)Math.sin(a)*7,12+(float)Math.cos(a)*10,12+(float)Math.sin(a)*10,p);}}
                c.restore();
            }
            @Override public void setAlpha(int a){p.setAlpha(a);}
            @Override public void setColorFilter(android.graphics.ColorFilter c){p.setColorFilter(c);}
            @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
        };
    }
    private void headerAction(LinearLayout parent,Button action,String accessible,boolean compact){
        action.setContentDescription(accessible);action.setText("");action.setPadding(0,0,0,0);
        StateListDrawable bg=new StateListDrawable();bg.addState(new int[]{android.R.attr.state_focused},glass(0xcc244c68,ACCENT,3,12));bg.addState(new int[]{android.R.attr.state_selected},glass(0x99294c65,ACCENT,2,12));bg.addState(new int[]{},glass(0x66334759,0x88678da8,1,12));
        android.graphics.drawable.LayerDrawable layers=new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{bg,headerIcon(accessible)});
        layers.setLayerSize(1,px(23),px(23));layers.setLayerGravity(1,Gravity.CENTER);action.setBackground(layers);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(px(isTv?48:44),px(isTv?48:44));params.setMargins(px(3),0,px(3),0);parent.addView(action,params);
    }
    private void buildUi(){
        outer=new LinearLayout(this);outer.setOrientation(LinearLayout.VERTICAL);outer.setBackgroundColor(BG);
        outer.setPadding(px(edgePadding()),px(4),px(edgePadding()),px(4));setContentView(outer);
        outer.setOnApplyWindowInsetsListener((v,insets)->{
            if(pipMode||fullscreen)v.setPadding(0,0,0,0);else v.setPadding(px(edgePadding())+insets.getSystemWindowInsetLeft(),px(4)+insets.getSystemWindowInsetTop(),px(edgePadding())+insets.getSystemWindowInsetRight(),px(4)+insets.getSystemWindowInsetBottom());return insets;
        });
        primaryNav=new LinearLayout(this);primaryNav.setOrientation(LinearLayout.HORIZONTAL);
        primaryNav.setGravity(Gravity.CENTER_VERTICAL);primaryNav.setPadding(px(3),px(2),px(3),px(3));
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff132635,BG,0xff0d1a29}));
        outer.addView(root,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout header=new LinearLayout(this);header.setOrientation(LinearLayout.VERTICAL);header.setPadding(px(8),px(4),px(8),px(4));header.setBackground(glass(0xaa1b3044,0x554e7592,1,16));
        LinearLayout.LayoutParams headLp=new LinearLayout.LayoutParams(-1,-2);headLp.bottomMargin=px(8);root.addView(header,headLp);
        LinearLayout brand=horizontal();brand.setPadding(px(2),px(2),px(2),px(2));header.addView(brand,new LinearLayout.LayoutParams(-1,-2));
        TextView logo=text("▶ UltraCine",isTv?24:21,TEXT,true);android.text.SpannableString brandText=new android.text.SpannableString("▶ UltraCine");brandText.setSpan(new android.text.style.ForegroundColorSpan(ACCENT),0,1,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);logo.setText(brandText);logo.setSingleLine(true);logo.setEllipsize(TextUtils.TruncateAt.END);brand.addView(logo,isTv?new LinearLayout.LayoutParams(-2,-2):new LinearLayout.LayoutParams(0,-2,1));
        if(isTv){
            HorizontalScrollView sc=new HorizontalScrollView(this);sc.setHorizontalScrollBarEnabled(false);sc.setFillViewport(false);sc.addView(primaryNav);navScroll=sc;
            LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(0,-2,1);np.setMargins(px(15),0,px(7),0);brand.addView(sc,np);
        }else{navScroll=primaryNav;header.addView(primaryNav,new LinearLayout.LayoutParams(-1,-2));}
        Button searchAction=button("",()->{select("Todos");search.requestFocus();if(!isTv)((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(search,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);});
        headerAction(brand,searchAction,"Busca geral",true);
        favoritesShortcut=button("",()->select("Favoritos"));headerAction(brand,favoritesShortcut,"Favoritos",true);
        Button settingsAction=button("",this::settingsDialog);headerAction(brand,settingsAction,"Configurações",true);
        profileName=text("",12,ACCENT,true);root.addView(profileName);updateProfileLabel();
        status=text("",12,MUTED,false);status.setMaxLines(2);root.addView(status);
        workspace=new LinearLayout(this);workspace.setOrientation(LinearLayout.VERTICAL);root.addView(workspace,new LinearLayout.LayoutParams(-1,0,1));
        playerBox=new LinearLayout(this);playerBox.setOrientation(LinearLayout.VERTICAL);playerBox.setVisibility(View.GONE);workspace.addView(playerBox,new LinearLayout.LayoutParams(-1,-2));
        playerChrome=new LinearLayout(this);playerChrome.setOrientation(LinearLayout.VERTICAL);playerBox.addView(playerChrome,new LinearLayout.LayoutParams(-1,-2));
        title=text("Reprodução",isTv?20:15,TEXT,true);title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);playerChrome.addView(title);playerStatus=text("",12,ACCENT,false);playerStatus.setMaxLines(2);playerStatus.setVisibility(View.GONE);playerChrome.addView(playerStatus);
        video=new PlayerView(this);video.setUseController(true);View nativeSettings=video.findViewById(androidx.media3.ui.R.id.exo_settings);if(nativeSettings!=null)nativeSettings.setVisibility(View.GONE);video.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING);video.setBackgroundColor(Color.BLACK);
        video.setControllerShowTimeoutMs(4000);video.setControllerHideOnTouch(true);video.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) visibility->updateVodControls());
        video.setFocusable(true);video.setVisibility(View.GONE);
        videoStage=new FrameLayout(this);videoStage.setBackgroundColor(Color.BLACK);playerBox.addView(videoStage,new LinearLayout.LayoutParams(-1,px(isTv?235:185)));
        videoStage.addView(video,new FrameLayout.LayoutParams(-1,-1));
        gestureIndicator=text("",17,TEXT,true);gestureIndicator.setPadding(px(16),px(10),px(16),px(10));gestureIndicator.setBackground(shape(0xdb102136,ACCENT,1));gestureIndicator.setVisibility(View.GONE);videoStage.addView(gestureIndicator,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));installGestures();
        radioPanel=new LinearLayout(this);radioPanel.setOrientation(LinearLayout.VERTICAL);radioPanel.setPadding(px(16),px(12),px(16),px(12));radioPanel.setBackground(shape(0xff193746,0xff385b68,1));
        radioPanel.addView(text("Reprodução de áudio",18,ACCENT,true));radioToggle=button("Pausar",()->{if(player!=null){if(player.getPlaybackState()==Player.STATE_ENDED){player.seekToDefaultPosition();player.prepare();player.play();}else if(player.getPlayWhenReady())player.pause();else player.play();updateRadioToggle();}});add(radioPanel,radioToggle);radioPanel.setVisibility(View.GONE);playerBox.addView(radioPanel,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout controls=scrollingRow(playerChrome);playerControls=(View)controls.getParent();
        add(controls,button("Parar",()->stop(true)));
        fullAction=addVideoAction(controls,"Tela cheia",this::toggleFullscreen);
        add(controls,button("Ajustes do player",this::playerOptions));
        skipIntroAction=button("Pular abertura",this::skipIntro);
        FrameLayout.LayoutParams skipLp=new FrameLayout.LayoutParams(-2,-2,Gravity.END|Gravity.CENTER_VERTICAL);
        skipLp.rightMargin=px(16);videoStage.addView(skipIntroAction,skipLp);skipIntroAction.setVisibility(View.GONE);
        quickCaptions=addVideoAction(controls,"Legendas",()->trackDialog(C.TRACK_TYPE_TEXT,"Legendas"));
        quickAudio=button("Áudio",()->trackDialog(C.TRACK_TYPE_AUDIO,"Áudio"));add(controls,quickAudio);
        nextAction=addVideoAction(controls,"Próximo episódio",this::nextEpisode);
        cancelNextAction=button("Cancelar próximo",()->cancelNext(true));add(controls,cancelNextAction);cancelNextAction.setVisibility(View.GONE);
        if(pipSupported())pipAction=addVideoAction(controls,"Janela flutuante",this::enterPip);
        previousAction=button("Último canal",this::previousChannel);add(controls,previousAction);
        add(controls,button("Reconectar",this::manualReconnect));
        channelDownAction=button("Canal −",()->channelStep(-1));add(controls,channelDownAction);
        channelUpAction=button("Canal +",()->channelStep(1));add(controls,channelUpAction);
        liveEdgeAction=button("Ao vivo",this::returnToLive);add(controls,liveEdgeAction);
        otherSourcesAction=button("Outras fontes",()->{if(current!=null&&!qaMode)sourceChoice(ChannelGroupCore.alternatives(entries,current),"Escolher fonte",this::openEntry);});add(controls,otherSourcesAction);
        add(controls,button("Diagnóstico",this::playbackDiagnostics));
        libraryPane=new LinearLayout(this);libraryPane.setOrientation(LinearLayout.VERTICAL);workspace.addView(libraryPane,new LinearLayout.LayoutParams(-1,0,1));
        sectionHead=horizontal();sectionHead.setPadding(px(1),px(7),px(1),px(6));
        sectionTitle=text("",isTv?19:18,TEXT,true);sectionTitle.setSingleLine(true);sectionTitle.setEllipsize(TextUtils.TruncateAt.END);sectionHead.addView(sectionTitle,new LinearLayout.LayoutParams(0,-2,1));
        total=text("",12,MUTED,false);total.setSingleLine(true);sectionHead.addView(total,new LinearLayout.LayoutParams(-2,-2));libraryPane.addView(sectionHead,new LinearLayout.LayoutParams(-1,-2));
        search=new EditText(this);search.setSingleLine(true);search.setTextColor(TEXT);search.setHintTextColor(MUTED);search.setHint("Buscar na biblioteca");search.setTextSize(isTv?19:15);search.setBackground(shape(CARD,0xff334356,1));search.setPadding(px(10),px(9),px(10),px(9));libraryPane.addView(search,new LinearLayout.LayoutParams(-1,-2));
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){bulkOffset=0;bulkPendingFocus=null;visibleLimit=80;handler.removeCallbacks(refreshCatalog);handler.postDelayed(refreshCatalog,150);}public void afterTextChanged(Editable e){}});
        filters=scrollingRow(libraryPane);filterScroll=(View)filters.getParent();
        
        libraryScroll=new ScrollView(this);catalog=new LinearLayout(this);catalog.setOrientation(LinearLayout.VERTICAL);libraryScroll.addView(catalog);libraryPane.addView(libraryScroll,new LinearLayout.LayoutParams(-1,0,1));
        resumePanel=new LinearLayout(this);resumePanel.setOrientation(LinearLayout.VERTICAL);root.addView(resumePanel,new LinearLayout.LayoutParams(-1,-2));resumePanel.setVisibility(View.GONE);
        for(int i=0;i<navLabels.length;i++){final String target=navTargets[i];Button tab=button(navLabels[i],()->select(target));tab.setTag(target);tab.setId(View.generateViewId());navAppearance(tab);primaryTabs.add(tab);}
        layoutPrimaryNavigation();
        render();if(isTv)focusPrimary();resizePlayer();
    }
    private int primaryColumnCount(){
        if(isTv)return navLabels.length;
        Configuration c=getResources().getConfiguration();float scale=Math.max(1f,c.fontScale);
        return c.screenWidthDp>=620*scale?6:c.screenWidthDp>=280*scale?3:2;
    }
    private void layoutPrimaryNavigation(){
        if(primaryNav==null||primaryTabs.isEmpty())return;
        int count=primaryColumnCount();if(count==navColumns)return;navColumns=count;
        for(Button tab:primaryTabs)if(tab.getParent() instanceof ViewGroup)((ViewGroup)tab.getParent()).removeView(tab);
        primaryNav.removeAllViews();primaryNav.setOrientation(count==6?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        int height=isTv?44:Math.max(44,Math.round(40*Math.max(1f,getResources().getConfiguration().fontScale)));
        LinearLayout row=primaryNav;
        for(int i=0;i<primaryTabs.size();i++){
            if(count<6&&i%count==0){row=horizontal();primaryNav.addView(row,new LinearLayout.LayoutParams(-1,-2));}
            Button tab=primaryTabs.get(i);
            LinearLayout.LayoutParams lp;
            if(isTv){tab.setPadding(px(10),px(5),px(10),px(5));lp=new LinearLayout.LayoutParams(-2,px(height));lp.rightMargin=px(3);}
            else{tab.setPadding(px(3),px(2),px(3),px(2));tab.setTextSize(14);tab.setMinimumWidth(0);tab.setMinWidth(0);tab.setSingleLine(false);tab.setMaxLines(2);tab.setGravity(Gravity.CENTER);lp=new LinearLayout.LayoutParams(0,px(height),1);lp.setMargins(px(2),px(1),px(2),px(1));}
            row.addView(tab,lp);
        }
        if(isTv)for(int i=0;i<primaryTabs.size();i++){
            View tab=primaryTabs.get(i);tab.setNextFocusLeftId(primaryTabs.get(Math.max(0,i-1)).getId());tab.setNextFocusRightId(primaryTabs.get(Math.min(primaryTabs.size()-1,i+1)).getId());
        }
    }
    private Button primaryButton(String label,Runnable action){
        Button b=button(label,action);b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);b.setTextColor(0xff071522);
        StateListDrawable states=new StateListDrawable();states.addState(new int[]{android.R.attr.state_focused},shape(ACCENT,Color.WHITE,3));states.addState(new int[]{android.R.attr.state_pressed},shape(0xffbde5ff,ACCENT,2));states.addState(new int[]{},shape(ACCENT,ACCENT,1));b.setBackground(states);return b;
    }
    private void navAppearance(Button b){
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused},shape(0xff254964,ACCENT,3));
        states.addState(new int[]{android.R.attr.state_pressed},shape(0xff254964,ACCENT,2));
        states.addState(new int[]{android.R.attr.state_selected},shape(0xff193c58,0xff42799c,1));
        states.addState(new int[]{},glass(Color.TRANSPARENT,0,0,11));b.setBackground(states);
    }
    private Button addVideoAction(LinearLayout parent,String name,Runnable action){Button b=button(name,action);videoActions.add(b);add(parent,b);return b;}
    private boolean radio(){return current!=null&&current.category.equals("Rádios");}
    private void updateRadioToggle(){if(radioToggle!=null&&radio())radioToggle.setText(player!=null&&player.getPlaybackState()!=Player.STATE_ENDED&&player.getPlayWhenReady()?"Pausar":"Reproduzir");}
    private void configurePlaybackUi(){
        boolean audio=radio();if(video==null||radioPanel==null)return;
        video.setVisibility(audio?View.GONE:View.VISIBLE);videoStage.setVisibility(audio||player==null?View.GONE:View.VISIBLE);radioPanel.setVisibility(audio&&!pipMode?View.VISIBLE:View.GONE);
        for(View action:videoActions)action.setVisibility(audio?View.GONE:View.VISIBLE);
        fullAction.setText(fullscreen?"Sair da tela cheia":"Tela cheia");
        if(vodLandscape){fullAction.setVisibility(View.GONE);if(pipAction!=null)pipAction.setVisibility(View.GONE);}
        boolean vod=vodEntry(current)||qaMode&&!audio;
        previousAction.setVisibility(!vod&&current!=null&&LibraryCore.live(current)&&!RecentCore.channels(entries,current,System.currentTimeMillis()).isEmpty()?View.VISIBLE:View.GONE);
        otherSourcesAction.setVisibility(!qaMode&&current!=null&&ChannelGroupCore.alternatives(entries,current).size()>1?View.VISIBLE:View.GONE);
        if(nextAction!=null)nextAction.setVisibility(!qaMode&&!audio&&current!=null&&nextCandidate()!=null?View.VISIBLE:View.GONE);
        cancelNextAction.setVisibility(countdownActive?View.VISIBLE:View.GONE);updateLiveActions();updateVodControls();
        updateRadioToggle();
    }
    private boolean liveWorkspace(){return "TV ao vivo".equals(filter)&&selectedTitle==null&&selectedSeries==null;}
    private void visionDialog(){
        if(player==null||radio()){message("Inicie um vídeo para ajustar a imagem.");return;}
        String[] choices={"Formato original (sem corte)","Preencher tela (corte proporcional)"};
        final String profile=profileState.active;
        new AlertDialog.Builder(this).setTitle("Ultra Vision").setSingleChoiceItems(choices,PlayerExperience.image(this,profile).ordinal(),(d,n)->{
            if(profile.equals(profileState.active)){PlayerExperience.setImage(this,profile,PlayerExperienceCore.Image.values()[n]);PlayerExperience.apply(this,profile,video);}d.dismiss();
        }).setNegativeButton("Fechar",null).show();
    }
    private void arrangeWorkspace(){
        if(workspace==null)return;
        boolean active=player!=null,exclusive=active&&(fullscreen||pipMode),live=liveWorkspace();
        // The catalog owns the entire workspace until a user actually starts a source.
        boolean split=active&&(isTv||mobileLandscape())&&live&&!exclusive;
        workspace.setOrientation(split?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        playerBox.setLayoutParams(exclusive?new LinearLayout.LayoutParams(-1,0,1):split?new LinearLayout.LayoutParams(0,-1,2.25f):new LinearLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams pane=split?new LinearLayout.LayoutParams(0,-1,1):new LinearLayout.LayoutParams(-1,0,1);if(split)pane.leftMargin=px(12);libraryPane.setLayoutParams(pane);
        libraryPane.setVisibility(exclusive?View.GONE:View.VISIBLE);
        for(int i=0;i<root.getChildCount();i++){View child=root.getChildAt(i);if(child!=workspace)child.setVisibility(exclusive?View.GONE:View.VISIBLE);}
        navScroll.setVisibility(exclusive?View.GONE:View.VISIBLE);
        primaryNav.setVisibility(exclusive?View.GONE:View.VISIBLE);
        updateProfileLabel();status.setVisibility(!exclusive&&status.length()>0?View.VISIBLE:View.GONE);
        playerBox.setVisibility(active?View.VISIBLE:View.GONE);placeCinemaChrome(exclusive&&!pipMode&&!radio());title.setVisibility(active&&!pipMode?View.VISIBLE:View.GONE);
        updateVodControls();
        playerStatus.setVisibility(active&&fullscreen&&!pipMode&&playerStatus.length()>0?View.VISIBLE:View.GONE);
        if(active)configurePlaybackUi();else{video.setVisibility(View.GONE);videoStage.setVisibility(View.GONE);radioPanel.setVisibility(View.GONE);}
        if(pipMode){video.setVisibility(View.VISIBLE);videoStage.setVisibility(View.VISIBLE);radioPanel.setVisibility(View.GONE);}
        if(exclusive)videoStage.setLayoutParams(new LinearLayout.LayoutParams(-1,0,1));
        else{videoStage.setLayoutParams(new LinearLayout.LayoutParams(-1,px(185)));resizePlayer();}
        refreshResumeShelf();
    }
    private void refreshResumeShelf(){
        if(resumePanel==null)return;resumePanel.removeAllViews();
        if(!isTv||!liveWorkspace()||player!=null||fullscreen||pipMode){resumePanel.setVisibility(View.GONE);return;}
        List<LibraryCore.Entry> resume=index().search("Continuar","",null,false,false);
        if(resume.isEmpty()){resumePanel.setVisibility(View.GONE);return;}
        resumePanel.setVisibility(View.VISIBLE);resumePanel.addView(text("Continue assistindo",16,TEXT,true));
        LinearLayout shelf=scrollingRow(resumePanel);
        for(LibraryCore.Entry e:resume.subList(0,Math.min(6,resume.size()))){
            Button card=button(e.name+" • Retomar",()->openEntry(e));card.setMaxLines(2);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(px(170),px(62));lp.setMargins(px(3),px(3),px(3),px(3));shelf.addView(card,lp);attachPoster(card,ArtworkCore.entry(e));
        }
    }
    private void resizePlayer(){
        if(video==null||fullscreen||pipMode)return;
        int h=getResources().getConfiguration().screenHeightDp,w=getResources().getConfiguration().screenWidthDp;
        int size=(isTv||mobileLandscape())&&liveWorkspace()?Math.max(90,Math.min((int)(h*.46),(int)(w*.64*9/16))):Math.max(88,Math.min(isTv?280:200,Math.min(h/4,w*9/16)));
        videoStage.getLayoutParams().height=px(size);videoStage.requestLayout();
    }
    private void toggleFullscreen(){
        if(player==null||pipMode||radio()||vodLandscape)return;
        fullscreen=!fullscreen;if(!fullscreen)restoreBrightness();arrangeWorkspace();
        immersive();
        if(!fullscreen)render();
        video.requestFocus();
    }
    private boolean pipSupported(){
        return !isTv&&Build.VERSION.SDK_INT>=26&&getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE);
    }
    private void enterPip(){
        if(!pipSupported()||player==null||pipMode||radio()||player.getPlaybackState()==Player.STATE_ENDED)return;
        if(player.getVideoSize().width<=0||player.getVideoSize().height<=0){message("Aguarde o vídeo ficar disponível.");return;}
        try{
            android.graphics.Rect source=new android.graphics.Rect();video.getGlobalVisibleRect(source);
            PictureInPictureParams.Builder params=new PictureInPictureParams.Builder().setAspectRatio(new android.util.Rational(16,9));
            if(!source.isEmpty())params.setSourceRectHint(source);
            if(enterPictureInPictureMode(params.build())){
                primaryNav.setVisibility(View.GONE);
            }else message("O aparelho não liberou a janela flutuante.");
        }catch(IllegalStateException|IllegalArgumentException|SecurityException ex){message("Janela flutuante indisponível neste aparelho.");}
    }
    @Override public void onPictureInPictureModeChanged(boolean inPip,Configuration c){
        super.onPictureInPictureModeChanged(inPip,c);
        if(root==null||video==null)return;pipMode=inPip;
        arrangeWorkspace();
        if(inPip){outer.setPadding(0,0,0,0);video.hideController();video.setUseController(false);}
        else{applyPadding();video.setUseController(true);if(!fullscreen)render();}
    }
    @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);if(workspace!=null){layoutPrimaryNavigation();arrangeWorkspace();resizePlayer();applyPadding();if(!fullscreen&&!pipMode&&posterSection())render();}}
    private String guideTime(long time){
        return new java.text.SimpleDateFormat("dd/MM HH:mm",new Locale("pt","BR")).format(new Date(time));
    }
    private String guideSummary(LibraryCore.Entry e,long now){
        if(guide.programmeCount==0)return profileState.restricted()?"Guia indisponível neste perfil":"Guia não importado";
        if(guide.match(e)==null)return "Canal sem associação no guia";
        GuideCore.Programme active=guide.now(e,now),next=guide.next(e,now);
        String a=active==null?"Sem programação atual":"Agora: "+active.title+" • até "+guideTime(active.end);
        return next==null?a:a+"\nA seguir: "+guideTime(next.start)+" • "+next.title;
    }
    private void refreshGuideLabels(){
        long time=System.currentTimeMillis();
        for(Map.Entry<TextView,LibraryCore.Entry> e:guideLabels.entrySet()){e.getKey().setText(guideSummary(e.getValue(),time));e.getKey().setVisibility(guide.programmeCount>0?View.VISIBLE:View.GONE);}
        if(liveGuideInfo!=null)liveGuideInfo.setText(guide.programmeCount>0?"Guia importado em "+guideTime(guide.importedAt)+" • horários do aparelho":profileState.restricted()?"Guia indisponível neste perfil.":"Importe um guia XMLTV para visualizar os horários.");
    }
    private void previousChannel(){
        List<LibraryCore.Entry> recent=RecentCore.channels(entries,current,System.currentTimeMillis());
        if(recent.isEmpty()){message("Ainda não há outro canal assistido neste perfil.");return;}
        choose(recent.get(0),0);
    }
    private void clearHistory(){
        if(!writable||switchingProfile)return;
        new AlertDialog.Builder(this).setTitle("Limpar canais recentes?").setMessage("Remove apenas o histórico deste perfil. Favoritos, fontes e progresso de filmes e séries são preservados.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Limpar",(d,n)->{
                Map<LibraryCore.Entry,Long> before=new IdentityHashMap<>();
                for(LibraryCore.Entry e:entries)if(LibraryCore.live(e)&&e.lastPlayed>0){before.put(e,e.lastPlayed);e.lastPlayed=0;}
                if(!persist()){for(Map.Entry<LibraryCore.Entry,Long> e:before.entrySet())e.getKey().lastPlayed=e.getValue();return;}
                render();message("Histórico de canais limpo neste perfil.");
            }).show();
    }
    private void recordViewed(){
        if(historyRecorded||qaMode||current==null||!entries.contains(current)||!OnDemandCore.allowed(current)||!vodEntry(current)||!writable)return;
        historyRecorded=true;long old=current.lastPlayed;current.lastPlayed=System.currentTimeMillis();if(!persist())current.lastPlayed=old;
    }
    private void renderLiveControls(){
        List<LibraryCore.Entry> all=index().search("TV ao vivo","",null,false,false);
        if(all.isEmpty())return;
        LinearLayout modes=scrollingRow(catalog);
        for(String name:new String[]{"Todos","Favoritos","Recentes"}){
            Button choice=anchor(button(name,()->{liveView=name;visibleLimit=80;render();if(!isTv)libraryScroll.scrollTo(0,0);}),"live:"+name);choice.setSelected(liveView.equals(name));add(modes,choice);
        }
        boolean showGroups=liveGroup!=null||index().groups("TV ao vivo").size()>1,showSort=all.size()>1&&!liveView.equals("Recentes");
        boolean showMulti=MultiViewCore.hasPair(all);
        if(showGroups||showSort||showMulti){
            LinearLayout row=scrollingRow(catalog);
            if(showGroups){groupButton=button(liveGroup==null?"Todos os grupos":"Grupo: "+(liveGroup.isEmpty()?"Sem grupo":LibraryCore.truncate(liveGroup,28)),this::groupDialog);add(row,groupButton);}
            if(showSort){sortButton=button(liveFavoritesFirst?"Favoritos primeiro":"Ordem A–Z",()->{liveFavoritesFirst=!liveFavoritesFirst;render();if(isTv&&sortButton!=null)sortButton.requestFocus();});add(row,sortButton);}
            if(showMulti)add(row,button("Multitelas",this::multiViewDialog));
        }
        if(guide.programmeCount>0){liveGuideInfo=text("",12,MUTED,false);catalog.addView(liveGuideInfo);refreshGuideLabels();}
    }
    private void multiViewDialog(){
        if(switchingProfile||busy||!profilesReadable)return;
        ActivityManager manager=(ActivityManager)getSystemService(ACTIVITY_SERVICE);
        if(manager!=null&&manager.isLowRamDevice()){message("Multitelas não disponível em aparelhos de memória reduzida.");return;}
        List<LibraryCore.Entry> choices=MultiViewCore.eligible(entries);
        if(choices.size()<2){message("Cadastre pelo menos dois canais HTTPS autorizados para usar multitelas.");return;}
        String[] labels=new String[choices.size()];for(int i=0;i<labels.length;i++)labels[i]=choices.get(i).name+(choices.get(i).group.isEmpty()?"":" • "+choices.get(i).group);
        new AlertDialog.Builder(this).setTitle("Selecione o canal A").setItems(labels,(d,n)->{
            LibraryCore.Entry first=choices.get(n);List<LibraryCore.Entry> other=new ArrayList<>(choices);other.remove(first);
            String[] remaining=new String[other.size()];for(int i=0;i<remaining.length;i++)remaining[i]=other.get(i).name;
            new AlertDialog.Builder(this).setTitle("Selecione o canal B").setItems(remaining,(x,y)->{
                LibraryCore.Entry second=other.get(y);
                new AlertDialog.Builder(this).setTitle("Abrir duas transmissões").setMessage("Serão usados dois players simultâneos. O aparelho e o provedor precisam permitir duas reproduções. Apenas um áudio fica ativo.")
                    .setNegativeButton("Cancelar",null).setPositiveButton("Abrir",(a,b)->openMultiView(first,second)).show();
            }).setNegativeButton("Cancelar",null).show();
        }).setNegativeButton("Cancelar",null).show();
    }
    private void openMultiView(LibraryCore.Entry first,LibraryCore.Entry second){
        if(!MultiViewCore.valid(first,second,entries)||busy||switchingProfile)return;
        stop(false);Intent intent=new Intent(this,MultiViewActivity.class);LibraryCore.Entry[] chosen={first,second};
        for(int k=0;k<2;k++){intent.putExtra(MultiViewActivity.URL[k],chosen[k].url);intent.putExtra(MultiViewActivity.NAME[k],chosen[k].name);intent.putExtra(MultiViewActivity.FORMAT[k],chosen[k].format);}
        startActivity(intent);
    }
    private void groupDialog(){
        TreeSet<String> groups=new TreeSet<>((a,b)->{int c=LibraryCore.normalize(a).compareTo(LibraryCore.normalize(b));return c!=0?c:a.compareTo(b);});
        for(LibraryCore.Entry e:entries)if(LibraryCore.live(e))groups.add(e.group);
        List<String> values=new ArrayList<>(groups);List<String> labels=new ArrayList<>();labels.add("Todos os grupos");
        for(String g:values)labels.add(g.isEmpty()?"Sem grupo":g);
        new AlertDialog.Builder(this).setTitle("Grupos de canais").setItems(labels.toArray(new String[0]),(d,n)->{
            liveGroup=n==0?null:values.get(n-1);visibleLimit=80;render();libraryScroll.scrollTo(0,0);if(isTv&&groupButton!=null)groupButton.requestFocus();
        }).setNegativeButton("Fechar",null).show();
    }
    private void programmeDialog(LibraryCore.Entry e){
        long now=System.currentTimeMillis();List<GuideCore.Programme> upcoming=guide.schedule(e,now,24);
        StringBuilder note=new StringBuilder();
        if(upcoming.isEmpty())note.append(guide.match(e)==null?"Nenhum canal correspondente no guia. Importe o XMLTV ou vincule o identificador correto.":"O guia não contém horários futuros deste canal. Importe uma versão atualizada.");
        else for(GuideCore.Programme p:upcoming){if(note.length()>0)note.append("\n\n");note.append(guideTime(p.start)).append(" – ").append(guideTime(p.end)).append("\n").append(p.title);}
        AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle("Programação • "+e.name).setMessage(note.toString()).setPositiveButton("Assistir",(d,n)->choose(e)).setNegativeButton("Fechar",null);
        if(!profileState.restricted())builder.setNeutralButton("Importar guia",(d,n)->guideDialog());builder.show();
    }
    private void channelIdDialog(LibraryCore.Entry e){
        if(!admin())return;LinearLayout body=dialogBody();EditText id=field("ID XMLTV (tvg-id)",false);id.setText(e.tvgId);body.addView(id);
        body.addView(text("Use o identificador exato fornecido pelo seu guia. Deixe vazio para buscar pelo nome quando ele for único.",13,MUTED,false));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Vincular canal ao guia").setView(body).setPositiveButton("Salvar",null).setNegativeButton("Cancelar",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String value=id.getText().toString().trim();if(value.length()>200){id.setError("Máximo de 200 caracteres.");return;}
            if(!admin())return;String previous=e.tvgId;e.tvgId=value;if(!persist())e.tvgId=previous;dialog.dismiss();render();
        }));dialog.show();
    }
    private void guideDialog(){
        if(!admin())return;
        if(busy){message("Aguarde a importação em andamento.");return;}
        String info=guide.programmeCount==0?"Nenhum guia importado":guide.channels()+" canais no guia • "+guide.programmeCount+" programas";
        String[] options=lastGuideUrl==null?new String[]{"Importar arquivo XMLTV / GZ","Consultar guia HTTPS"}:new String[]{"Importar arquivo XMLTV / GZ","Consultar guia HTTPS","Atualizar último endereço"};
        new AlertDialog.Builder(this).setTitle(info).setItems(options,(d,n)->{
            if(n==0){
                try{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");pendingPickerProfile=profileState.active;startActivityForResult(i,GUIDE_PICK);}
                catch(ActivityNotFoundException|SecurityException ex){pendingPickerProfile=null;message("Seletor indisponível; consulte um guia HTTPS.");}
            }else if(n==1)guideRemoteDialog();else if(lastGuideUrl!=null)downloadGuide(lastGuideUrl);
        }).setNegativeButton("Fechar",null).show();
    }
    private void guideRemoteDialog(){
        LinearLayout body=dialogBody();EditText url=field("Endereço HTTPS do XMLTV ou XML.GZ",true);body.addView(url);
        body.addView(text("Informe somente um guia autorizado. O endereço não é salvo no aparelho; o cache local é cifrado.",13,MUTED,false));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Consultar programação").setView(body).setPositiveButton("Consultar",null).setNegativeButton("Cancelar",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String u=LibraryCore.source(url.getText().toString().trim(),null);if(u==null||LibraryCore.cleartext(u)){url.setError("Informe uma URL HTTPS sem credenciais embutidas.");return;}
            dialog.dismiss();downloadGuide(u);
        }));dialog.show();
    }
    private void downloadGuide(String url){
        if(!LibraryCore.permitted(url,false))return;
        guideImport(()->{
            HttpURLConnection con=(HttpURLConnection)new URL(url).openConnection();
            con.setConnectTimeout(12000);con.setReadTimeout(15000);con.setInstanceFollowRedirects(false);con.setUseCaches(false);
            try{if(con.getResponseCode()!=200)throw new IOException("Guia indisponível.");try(InputStream in=con.getInputStream()){return GuideCore.parse(in);}}finally{con.disconnect();}
        },url);
    }
    private void guideImport(Callable<GuideCore.Guide> operation,String url){
        if(busy||!admin())return;busy=true;message("Verificando programação…");
        worker.submit(()->{
            try{GuideCore.Guide parsed=operation.call();store.writeGuide(parsed);runOnUiThread(()->{
                busy=false;if(isDestroyed()||isFinishing())return;guide=parsed;lastGuideUrl=url;
                if((filter.equals("TV ao vivo")||filter.equals("Agenda"))&&!fullscreen&&!pipMode)render();else refreshGuideLabels();
                message("Guia atualizado: "+guide.programmeCount+" programas. Não foram adicionadas fontes de vídeo.");
            });}catch(Exception ex){runOnUiThread(()->{busy=false;if(!isDestroyed())message("Guia não importado: confira arquivo, horários, limite de 8 MB e conexão. O guia anterior foi preservado.");});}
        });
    }
    private void updateProfileLabel(){
        if(profileName==null)return;
        profileName.setText(profilesReadable?"Perfil: "+profileState.current().name+(profileState.restricted()?" • restrito":""):"Perfis indisponíveis");
        profileName.setVisibility(pipMode||fullscreen||profilesReadable&&profileState.profiles.size()==1?View.GONE:View.VISIBLE);
    }
    private boolean profileReady(){
        if(!profilesReadable){message("Perfis indisponíveis; seus dados foram preservados.");return false;}
        if(Build.VERSION.SDK_INT<26){message("Perfis protegidos exigem Android 8 ou superior.");return false;}
        if(busy||pendingBackupPass!=null||pendingPickerProfile!=null||offeredCatalogImport!=null){message("Conclua a operação em andamento.");return false;}
        return true;
    }
    private void profileMenu(){
        if(!profileReady())return;
        if(profileState.restricted()){
            new AlertDialog.Builder(this).setTitle(profileState.current().name+" • restrito").setMessage("Somente as fontes selecionadas pelo responsável estão disponíveis.")
                .setPositiveButton("Trocar perfil com PIN",(d,n)->authenticateOwner(()->profileSwitchDialog(true))).setNegativeButton("Fechar",null).show();return;
        }
        String[] options=profileState.isOwner()?new String[]{"Trocar perfil","Criar perfil","Definir ou alterar PIN","Selecionar fontes de um perfil restrito"}:new String[]{"Trocar perfil"};
        new AlertDialog.Builder(this).setTitle("Perfis • "+profileState.current().name).setItems(options,(d,n)->{
            if(n==0)profileSwitchDialog(false);
            else if(n==1)authenticateOwner(this::createProfileDialog);
            else if(n==2)authenticateOwner(this::setPinDialog);
            else if(n==3)authenticateOwner(this::editRestrictedDialog);
        }).setNegativeButton("Fechar",null).show();
    }
    private EditText pinField(String hint){
        EditText e=field(hint,true);e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setSaveEnabled(false);e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(12)});return e;
    }
    private void protectDialog(AlertDialog d){if(d.getWindow()!=null)d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);}
    private void authenticateOwner(Runnable onSuccess){
        if(!profileReady())return;
        if(!profileState.hasPin()){if(profileState.isOwner())onSuccess.run();else message("PIN do responsável indisponível.");return;}
        long wait=profileState.blockedUntil-System.currentTimeMillis();
        if(wait>0){message("Aguarde "+((wait+999)/1000)+" segundos para tentar novamente.");return;}
        LinearLayout body=dialogBody();EditText pin=pinField("PIN do responsável");body.addView(pin);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Confirme o PIN").setView(body).setPositiveButton("Confirmar",null).setNegativeButton("Cancelar",null).create();
        d.setOnShowListener(dialog->{protectDialog(d);d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            char[] entered=secret(pin);if(entered.length<6){Arrays.fill(entered,'\0');pin.setError("Informe pelo menos 6 dígitos.");return;}
            d.dismiss();busy=true;ProfileCore.State snapshot=profileState;message("Verificando PIN…");
            worker.submit(()->{
                try{ProfileCore.Auth auth=ProfileCore.authenticate(snapshot,entered,System.currentTimeMillis());profileMetaStore.writeProfiles(auth.state);
                    runOnUiThread(()->{busy=false;if(isDestroyed())return;profileState=auth.state;
                        if(auth.allowed&&foreground)onSuccess.run();else message(auth.remainingMillis>0?"Tentativas bloqueadas temporariamente.":"PIN incorreto ou operação interrompida.");});
                }catch(Exception e){runOnUiThread(()->{busy=false;if(!isDestroyed())message("Não foi possível validar o PIN. Nenhum perfil foi trocado.");});}
                finally{Arrays.fill(entered,'\0');}
            });
        });});d.setOnDismissListener(x->pin.setText(""));d.show();
    }
    private void setPinDialog(){
        if(!profileReady()||!profileState.isOwner()||!writable)return;
        LinearLayout body=dialogBody();EditText pin=pinField("Novo PIN (6 a 12 dígitos)"),confirm=pinField("Repita o PIN");body.addView(pin);body.addView(confirm);
        body.addView(text("Guarde o PIN. Não há recuperação automática. É uma proteção local, não substitui o controle parental do aparelho.",13,MUTED,false));
        AlertDialog d=new AlertDialog.Builder(this).setTitle("PIN do responsável").setView(body).setPositiveButton("Salvar PIN",null).setNegativeButton("Cancelar",null).create();
        d.setOnShowListener(dialog->{protectDialog(d);d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            char[] a=secret(pin),b=secret(confirm);boolean valid=ProfileCore.validPin(a)&&Arrays.equals(a,b);Arrays.fill(b,'\0');
            if(!valid){Arrays.fill(a,'\0');pin.setError("Use 6 a 12 dígitos, evite sequências e confirme corretamente.");return;}
            d.dismiss();busy=true;ProfileCore.State snapshot=profileState;message("Protegendo PIN…");
            worker.submit(()->{try{
                ProfileCore.State next=ProfileCore.setPin(snapshot,a,true);profileMetaStore.writeProfiles(next);
                runOnUiThread(()->{busy=false;if(!isDestroyed()){profileState=next;message("PIN protegido e salvo.");}});
            }catch(Exception e){runOnUiThread(()->{busy=false;if(!isDestroyed())message("Falha ao salvar PIN. O anterior foi preservado.");});}finally{Arrays.fill(a,'\0');}});
        });});d.setOnDismissListener(x->{pin.setText("");confirm.setText("");});d.show();
    }
    private void createProfileDialog(){
        if(!profileReady()||!profileState.isOwner()||!writable)return;
        LinearLayout body=dialogBody();EditText name=field("Nome do perfil",false);name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(32)});body.addView(name);
        CheckBox restricted=new CheckBox(this);restricted.setText("Perfil restrito (fontes aprovadas)");body.addView(restricted);
        body.addView(text("Cada perfil tem biblioteca, favoritos e progresso próprios. Para restringir, configure primeiro o PIN.",13,MUTED,false));
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Criar perfil").setView(body).setPositiveButton("Continuar",null).setNegativeButton("Cancelar",null).create();
        d.setOnShowListener(x->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{
                ProfileCore.State next=ProfileCore.add(profileState,name.getText().toString(),restricted.isChecked(),true);ProfileCore.Profile created=next.profiles.get(next.profiles.size()-1);
                d.dismiss();if(created.restricted)chooseApproved(created,next,Collections.emptyList());else createProfile(next,created,Collections.emptyList());
            }catch(Exception e){name.setError(e.getMessage());}
        }));d.show();
    }
    private void chooseApproved(ProfileCore.Profile target,ProfileCore.State newState,List<LibraryCore.Entry> currentRows){
        if(!profileReady()||!profileState.isOwner()||!writable)return;
        ArrayList<LibraryCore.Entry> eligible=new ArrayList<>();for(LibraryCore.Entry e:entries)if(OnDemandCore.allowed(e)&&LibraryCore.permitted(e.url,false))eligible.add(e);
        Set<String> checked=new HashSet<>();for(LibraryCore.Entry e:currentRows)checked.add(e.url);
        String[] labels=new String[eligible.size()];boolean[] flags=new boolean[eligible.size()];
        for(int i=0;i<eligible.size();i++){LibraryCore.Entry e=eligible.get(i);labels[i]=e.name+" • "+e.category+(e.group.isEmpty()?"":" • "+e.group)+" • "+Uri.parse(e.url).getHost();flags[i]=checked.contains(e.url);}
        AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle("Fontes aprovadas • "+target.name).setNegativeButton("Cancelar",null);
        if(labels.length==0)builder.setMessage("Não há fontes HTTPS no perfil principal. O perfil restrito ficará vazio.");
        else builder.setMultiChoiceItems(labels,flags,(d,i,selected)->flags[i]=selected);
        builder.setPositiveButton("Confirmar seleção",(d,n)->{
            Set<String> selected=new HashSet<>();for(int i=0;i<eligible.size();i++)if(flags[i])selected.add(eligible.get(i).url);
            List<LibraryCore.Entry> approved=ProfileCore.approvedSources(eligible,currentRows,selected);
            if(newState!=null)createProfile(newState,target,approved);else saveApproved(target,approved);
        }).show();
    }
    private void createProfile(ProfileCore.State next,ProfileCore.Profile created,List<LibraryCore.Entry> rows){
        if(!profileReady()||!profileState.isOwner())return;busy=true;ProfileCore.State previous=profileState;message("Criando biblioteca isolada…");
        worker.submit(()->{
            try{profileMetaStore.writeProfiles(previous);new SecureLibrary(this,created.id).write(rows);profileMetaStore.writeProfiles(next);
                runOnUiThread(()->{busy=false;if(!isDestroyed()){profileState=next;updateProfileLabel();message("Perfil criado: "+created.name);}});
            }catch(Exception e){runOnUiThread(()->{busy=false;if(!isDestroyed())message("Perfil não criado; bibliotecas anteriores preservadas.");});}
        });
    }
    private void editRestrictedDialog(){
        if(!profileReady()||!profileState.isOwner()||!writable)return;
        List<ProfileCore.Profile> allowed=new ArrayList<>();List<String> names=new ArrayList<>();
        for(ProfileCore.Profile p:profileState.profiles)if(p.restricted){allowed.add(p);names.add(p.name);}
        if(allowed.isEmpty()){message("Você ainda não criou um perfil restrito.");return;}
        new AlertDialog.Builder(this).setTitle("Selecionar perfil restrito").setItems(names.toArray(new String[0]),(d,n)->{
            busy=true;ProfileCore.Profile target=allowed.get(n);worker.submit(()->{
                try{List<LibraryCore.Entry> rows=new SecureLibrary(this,target.id).read();runOnUiThread(()->{busy=false;if(!isDestroyed()&&foreground)chooseApproved(target,null,rows);});}
                catch(Exception e){runOnUiThread(()->{busy=false;if(!isDestroyed())message("Biblioteca do perfil indisponível; nenhuma alteração feita.");});}
            });
        }).setNegativeButton("Cancelar",null).show();
    }
    private void saveApproved(ProfileCore.Profile target,List<LibraryCore.Entry> rows){
        if(!profileReady()||!profileState.isOwner())return;busy=true;
        worker.submit(()->{try{new SecureLibrary(this,target.id).write(rows);runOnUiThread(()->{busy=false;if(!isDestroyed())message("Fontes autorizadas atualizadas.");});}
        catch(Exception e){runOnUiThread(()->{busy=false;if(!isDestroyed())message("Não foi possível atualizar as fontes.");});}});
    }
    private void profileSwitchDialog(boolean verified){
        if(!profileReady())return;
        List<ProfileCore.Profile> profiles=profileState.profiles;String[] labels=new String[profiles.size()];
        for(int i=0;i<profiles.size();i++){ProfileCore.Profile p=profiles.get(i);labels[i]=p.name+(p.restricted?" • restrito":"")+(p.id.equals(profileState.active)?" • ativo":"");}
        new AlertDialog.Builder(this).setTitle("Trocar perfil").setItems(labels,(d,n)->switchProfile(profiles.get(n).id,verified)).setNegativeButton("Fechar",null).show();
    }
    private void switchProfile(String target,boolean verified){
        if(!profileReady()||profileState.active.equals(target))return;
        final ProfileCore.State next;try{next=ProfileCore.activate(profileState,target,verified);}catch(Exception ex){message("Troca não autorizada.");return;}
        switchingProfile=true;if(localPreview!=null)localPreview.stop();stop(true);busy=true;message("Abrindo perfil…");SecureLibrary targetStore=new SecureLibrary(this,target);
        worker.submit(()->{
            try{
                List<LibraryCore.Entry> rows=targetStore.read();
                if(next.restricted())for(Iterator<LibraryCore.Entry> it=rows.iterator();it.hasNext();)if(!LibraryCore.permitted(it.next().url,false))it.remove();
                GuideCore.Guide loaded;try{loaded=targetStore.readGuide();}catch(Exception e){loaded=GuideCore.empty();}
                final GuideCore.Guide newGuide=loaded;profileMetaStore.writeProfiles(next);
                runOnUiThread(()->{busy=false;switchingProfile=false;if(isDestroyed())return;stop(false);clearSync();pendingOfficial=Collections.emptyList();profileState=next;artworkThumbs.evictAll();store=targetStore;entries.clear();entries.addAll(rows);if(!next.restricted())OpenCatalog.addMissing(entries);invalidateCatalog();guide=newGuide;writable=true;liveGroup=null;liveView="Todos";lastGuideUrl=null;select(OnDemandCore.HOME);focusPrimary();message("Perfil ativo: "+next.current().name);});
            }catch(Exception e){runOnUiThread(()->{busy=false;switchingProfile=false;if(!isDestroyed())message("Perfil indisponível. Troca cancelada; dados anteriores preservados.");});}
        });
    }
    private boolean metadataEnabled(){return metadata!=null&&profilesReadable&&!profileState.restricted()&&metadata.enabled(profileState.active);}
    private MetadataCore.Query bulkMetadataQuery(BulkCatalog.Title t){return new MetadataCore.Query(t.name,t.seasons>0||"Séries".equals(t.category)||"Doramas".equals(t.category),t.artworkId);}
    private MetadataCore.Query entryMetadataQuery(LibraryCore.Entry e){
        SeriesCore.Episode ep=SeriesCore.parse(e);return new MetadataCore.Query(ep==null?e.name:ep.title,ep!=null||"Séries".equals(e.category)||"Doramas".equals(e.category),ArtworkCore.entry(e));
    }
    private interface MetadataSink{void accept(TitleMetadata.Result r);}
    // Load the small set of cards actually visible, never the entire private catalogue.
    private void requestMetadata(View v,MetadataCore.Query q,MetadataSink sink,boolean detail){
        requestMetadata(v,q,sink,detail,false);
    }
    private void requestMetadata(View v,MetadataCore.Query q,MetadataSink sink,boolean detail,boolean force){
        if(!metadataEnabled()||q.title.isEmpty()||q.title.length()>240){
            if(detail)sink.accept(new TitleMetadata.Result("Título indisponível para consulta segura.",null));
            return;
        }
        final String profile=profileState.active;
        final java.util.concurrent.atomic.AtomicBoolean cancelled=new java.util.concurrent.atomic.AtomicBoolean(false);
        final boolean[] started={false};
        final Runnable[] work={null};
        final Runnable[] cleanup={null};
        Runnable start=()->{
            if(started[0]||cancelled.get()||isDestroyed()||!foreground||!v.isAttachedToWindow()||!metadataEnabled()||!profile.equals(profileState.active)||!v.getGlobalVisibleRect(new android.graphics.Rect()))return;
            started[0]=true;
            work[0]=()->{
                if(cancelled.get())return;
                TitleMetadata.Result result=null;
                try{if(metadata.enabled(profile))result=metadata.lookup(profile,q,()->!cancelled.get()&&metadataForeground&&!Thread.currentThread().isInterrupted(),force);}catch(Exception ignored){}
                final TitleMetadata.Result found=result;
                handler.post(()->{
                    if(cleanup[0]!=null)cleanup[0].run();
                    if(cancelled.get()||isDestroyed()||!v.isAttachedToWindow()||!metadataEnabled()||!profile.equals(profileState.active)){if(found!=null&&found.poster!=null)found.poster.recycle();return;}
                    if(found!=null)sink.accept(found);
                    else if(detail)sink.accept(new TitleMetadata.Result("Consulta interrompida ou indisponível. Tente novamente.",null));
                });
            };
            try{enqueueMetadata(work[0],detail);}
            catch(RejectedExecutionException ex){started[0]=false;if(detail){if(cleanup[0]!=null)cleanup[0].run();sink.accept(new TitleMetadata.Result("Busca ocupada. Tente novamente em instantes.",null));}}
        };
        ViewTreeObserver.OnScrollChangedListener scroll=start::run;
        ViewTreeObserver.OnGlobalLayoutListener layout=start::run;
        View.OnAttachStateChangeListener attach=new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View view){view.getViewTreeObserver().addOnScrollChangedListener(scroll);view.getViewTreeObserver().addOnGlobalLayoutListener(layout);view.post(start);}
            public void onViewDetachedFromWindow(View view){
                cancelled.set(true);if(work[0]!=null)metadataWorker.remove(work[0]);
                if(view.getViewTreeObserver().isAlive()){view.getViewTreeObserver().removeOnScrollChangedListener(scroll);view.getViewTreeObserver().removeOnGlobalLayoutListener(layout);}
                view.removeOnAttachStateChangeListener(this);
            }
        };
        cleanup[0]=()->{
            if(v.getViewTreeObserver().isAlive()){v.getViewTreeObserver().removeOnScrollChangedListener(scroll);v.getViewTreeObserver().removeOnGlobalLayoutListener(layout);}
            v.removeOnAttachStateChangeListener(attach);
        };
        v.addOnAttachStateChangeListener(attach);if(v.isAttachedToWindow())attach.onViewAttachedToWindow(v);
    }
    private void openOfficialTrailer(String key){
        if(!metadataEnabled()||!MetadataCore.trailerKey(key))return;
        if(localPreview!=null)localPreview.stop();
        try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://www.youtube.com/watch?v="+key)));}
        catch(ActivityNotFoundException|SecurityException ex){message("Não há aplicativo disponível para abrir o trailer oficial.");}
    }
    private void appendMetadata(LinearLayout parent,MetadataCore.Query query){appendMetadata(parent,query,true);}
    private void appendMetadata(LinearLayout parent,MetadataCore.Query query,boolean showPoster){
        if(!metadataEnabled()){
            if(profilesReadable&&!profileState.restricted()&&writable)add(parent,button("Ativar capas e informações",this::metadataSettings));
            return;
        }
        LinearLayout row=horizontal();row.setGravity(Gravity.TOP);
        ImageView image=new ImageView(this);image.setScaleType(ImageView.ScaleType.FIT_CENTER);image.setContentDescription("Capa do título");image.setVisibility(View.GONE);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(px(isTv?150:104),px(isTv?210:150));lp.rightMargin=px(12);row.addView(image,lp);
        TextView info=text("Buscando informações do TMDB…",15,TEXT,false);row.addView(info,new LinearLayout.LayoutParams(0,-2,1));parent.addView(row,new LinearLayout.LayoutParams(-1,-2));
        parent.addView(text("Dados e imagens: TMDB",11,MUTED,false));
        final String[] trailer={""};Button official=button("Trailer oficial",()->openOfficialTrailer(trailer[0]));official.setVisibility(View.GONE);add(parent,official);
        Button update=button("Atualizar capas e informações",()->{});update.setEnabled(false);add(parent,update);
        final boolean[] refreshing={true};
        MetadataSink sink=r->{refreshing[0]=false;update.setEnabled(true);
            info.setText(r.description+(r.stale?"\n\nInformações em cache • atualização indisponível.":"")+(r.notice.isEmpty()?"":"\n\n"+r.notice));
            if(r.poster!=null){if(showPoster){image.setImageBitmap(r.poster);image.setVisibility(View.VISIBLE);}else r.poster.recycle();}
            else{image.setImageDrawable(null);image.setVisibility(View.GONE);}
            trailer[0]=r.trailer;official.setVisibility(MetadataCore.trailerKey(r.trailer)?View.VISIBLE:View.GONE);
        };
        Runnable refresh=()->{if(!info.isAttachedToWindow()||refreshing[0])return;
            refreshing[0]=true;update.setEnabled(false);info.setText("Atualizando informações do TMDB…");requestMetadata(info,query,sink,true,true);};
        update.setOnClickListener(v->refresh.run());
        requestMetadata(info,query,sink,true);
        if(query.canLink()&&admin())add(parent,button("Vincular ou corrigir TMDB",()->{
            if(refreshing[0]){message("Aguarde a consulta atual.");return;}
            manualMetadata(query,()->{image.setImageDrawable(null);image.setVisibility(View.GONE);trailer[0]="";official.setVisibility(View.GONE);refresh.run();});
        }));
    }
    private void manualMetadata(MetadataCore.Query query,Runnable refresh){
        if(!admin()||!metadataEnabled()||!query.canLink())return;
        final String profile=profileState.active;
        LinearLayout body=dialogBody();
        body.addView(text("Título no catálogo: "+query.title,15,TEXT,true));
        body.addView(text("Informe o ID numérico do filme ou série correspondente no site do TMDB. Confira o resultado antes de vincular. A associação fica somente neste perfil e título local.",14,MUTED,false));
        EditText id=field("ID TMDB",false);id.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);body.addView(id);
        TextView result=text("Nenhum resultado confirmado.",14,TEXT,false);body.addView(result);
        Button confirm=button("Confirmar vínculo",()->{});confirm.setEnabled(false);body.addView(confirm);
        final java.util.concurrent.atomic.AtomicBoolean open=new java.util.concurrent.atomic.AtomicBoolean(true);
        final TitleMetadata.ManualChoice[] choice={null};
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Associação de metadados").setView(body).setPositiveButton("Consultar ID",null).setNeutralButton("Remover vínculo",null).setNegativeButton("Fechar",null).create();
        dialog.setOnDismissListener(d->open.set(false));
        dialog.setOnShowListener(d->{
            Button probe=dialog.getButton(AlertDialog.BUTTON_POSITIVE),remove=dialog.getButton(AlertDialog.BUTTON_NEUTRAL),close=dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            Runnable locked=()->{probe.setEnabled(false);remove.setEnabled(false);close.setEnabled(false);confirm.setEnabled(false);id.setEnabled(false);dialog.setCancelable(false);dialog.setCanceledOnTouchOutside(false);};
            Runnable ready=()->{probe.setEnabled(true);remove.setEnabled(true);close.setEnabled(true);id.setEnabled(true);confirm.setEnabled(choice[0]!=null);dialog.setCancelable(true);dialog.setCanceledOnTouchOutside(true);};
            TitleMetadata.Ticket active=()->open.get()&&metadataForeground&&!Thread.currentThread().isInterrupted();
            probe.setOnClickListener(v->{
                int requested=MetadataHealth.providerId(id.getText().toString());if(requested<=0){id.setError("Informe somente o ID numérico válido.");return;}
                choice[0]=null;locked.run();result.setText("Consultando o ID no TMDB…");
                try{enqueueMetadata(()->{
                    TitleMetadata.ManualChoice found=null;try{found=metadata.probeManual(profile,query,requested,active);}catch(Exception ignored){}
                    final TitleMetadata.ManualChoice candidate=found;
                    handler.post(()->{if(!open.get()||isDestroyed())return;choice[0]=candidate;result.setText(candidate==null?"ID não confirmado ou serviço indisponível. Nenhum vínculo foi alterado.":candidate.label+"\nConfira se é a obra correta.");ready.run();});
                });}catch(RejectedExecutionException e){result.setText("Busca ocupada. Tente novamente.");ready.run();}
            });
            confirm.setOnClickListener(v->{
                if(!admin()||!profile.equals(profileState.active)||choice[0]==null)return;
                final TitleMetadata.ManualChoice selected=choice[0];
                if(MetadataHealth.providerId(id.getText().toString())!=selected.id){choice[0]=null;confirm.setEnabled(false);result.setText("O ID mudou; consulte novamente.");return;}
                locked.run();
                try{enqueueMetadata(()->{
                    boolean success=false;try{success=metadata.saveManual(selected,active);}catch(Exception ignored){}
                    final boolean saved=success;handler.post(()->{if(!open.get()||isDestroyed())return;if(saved){dialog.dismiss();refresh.run();message("Vínculo TMDB confirmado.");}else{result.setText("Não foi possível salvar. Vínculo anterior preservado.");ready.run();}});
                });}catch(RejectedExecutionException e){ready.run();}
            });
            remove.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Remover associação manual?").setMessage("O título volta à busca automática. A fonte de reprodução não será alterada.").setPositiveButton("Remover",(inner,w)->{
                if(!admin()||!profile.equals(profileState.active))return;locked.run();
                try{enqueueMetadata(()->{boolean ok=true;try{metadata.removeManual(profile,query);}catch(Exception e){ok=false;}final boolean removed=ok;handler.post(()->{
                    if(!open.get()||isDestroyed())return;if(removed){dialog.dismiss();refresh.run();message("Busca automática restaurada.");}else{result.setText("Não foi possível remover o vínculo.");ready.run();}
                });});}catch(RejectedExecutionException e){ready.run();}
            }).setNegativeButton("Cancelar",null).show());
        });dialog.show();
    }
    private void pickLocalPreview(View owner,MetadataCore.Query query){
        if(!admin()||busy||query.title.isEmpty()||previewPickerQuery!=null)return;
        new AlertDialog.Builder(this).setTitle("Prévia autorizada").setMessage("Selecione um arquivo de vídeo seu ou autorizado. A prévia fica neste aparelho, sem som, por até 20 segundos. Não serão feitas buscas nem downloads de vídeos.")
            .setPositiveButton("Escolher arquivo",(d,n)->{
                if(!owner.isAttachedToWindow()||!admin())return;
                previewPickerProfile=profileState.active;previewPickerQuery=query;previewPickerOwner=owner;
                try{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("video/*");
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);startActivityForResult(i,PREVIEW_PICK);
                }catch(ActivityNotFoundException|SecurityException e){previewPickerProfile=null;previewPickerQuery=null;previewPickerOwner=null;message("Seletor de vídeo indisponível neste aparelho.");}
            }).setNegativeButton("Cancelar",null).show();
    }
    private void appendLocalPreview(LinearLayout parent,MetadataCore.Query query){
        if(localPreview==null||!profilesReadable||profileState.restricted()||query.title.isEmpty())return;
        String profile=profileState.active;
        LinearLayout group=new LinearLayout(this);group.setOrientation(LinearLayout.VERTICAL);parent.addView(group,new LinearLayout.LayoutParams(-1,-2));
        Uri clip=localPreview.get(profile,query);LinearLayout actions=scrollingRow(group);
        if(clip==null){add(actions,button("Adicionar prévia local",()->pickLocalPreview(group,query)));return;}
        TextView status=text("Prévia local • até 20 s, sem som",12,MUTED,false);group.addView(status);
        boolean[] tried={false};
        Runnable play=()->{tried[0]=true;if(foreground&&player==null&&!pipMode&&profile.equals(profileState.active)&&group.isAttachedToWindow())localPreview.play(group,clip,px(isTv?230:170),status);};
        add(actions,button("Ver prévia",play));add(actions,button("Parar prévia",()->{tried[0]=true;if(localPreview.owns(group))localPreview.stop();status.setText("Prévia parada");}));
        add(actions,button("Trocar prévia",()->pickLocalPreview(group,query)));
        add(actions,button("Remover prévia",()->{if(profile.equals(profileState.active)&&admin()){localPreview.remove(profile,query);render();}}));
        Runnable auto=()->{
            boolean visible=group.isAttachedToWindow()&&group.getGlobalVisibleRect(new android.graphics.Rect());
            if(localPreview.owns(group)&&(!visible||!foreground||player!=null||!profile.equals(profileState.active))){localPreview.stop();status.setText("Prévia parada");}
            if(tried[0]||isDestroyed()||!visible)return;
            if(!foreground||player!=null||!profile.equals(profileState.active)||!localPreview.auto(profile))return;
            tried[0]=true;play.run();
        };
        ViewTreeObserver.OnScrollChangedListener scroll=auto::run;ViewTreeObserver.OnGlobalLayoutListener layout=auto::run;
        View.OnAttachStateChangeListener attach=new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View v){v.getViewTreeObserver().addOnScrollChangedListener(scroll);v.getViewTreeObserver().addOnGlobalLayoutListener(layout);v.postDelayed(auto,500);}
            public void onViewDetachedFromWindow(View v){tried[0]=true;v.removeCallbacks(auto);if(localPreview.owns(group))localPreview.stop();
                if(v.getViewTreeObserver().isAlive()){v.getViewTreeObserver().removeOnScrollChangedListener(scroll);v.getViewTreeObserver().removeOnGlobalLayoutListener(layout);}v.removeOnAttachStateChangeListener(this);}
        };
        group.addOnAttachStateChangeListener(attach);if(group.isAttachedToWindow())attach.onViewAttachedToWindow(group);
    }
    private void showBulkPresentation(BulkCatalog.Title t){
        if(t.seasons==0){showBulkTitle(t);return;}
        String profile=profileState.active;int rev=bulkRevision;
        LinearLayout body=dialogBody();body.addView(text(CatalogPresentation.category(t.category)+(t.seasons>0?" · "+t.seasons+" temporadas":""),
            14,ACCENT,true));
        if(t.seasons>0)body.addView(text(t.items+" episódios",14,MUTED,false));
        boolean localArt=t.artworkId!=null&&store.hasArtwork(t.artworkId);
        if(localArt){ImageView picture=new ImageView(this);picture.setScaleType(ImageView.ScaleType.FIT_CENTER);picture.setContentDescription("Capa personalizada");body.addView(picture,new LinearLayout.LayoutParams(px(isTv?150:104),px(isTv?210:150)));picture.post(()->requestArtworkThumb(t.artworkId,320,picture,picture::setImageBitmap));}
        appendMetadata(body,bulkMetadataQuery(t),!localArt);
        appendLocalPreview(body,bulkMetadataQuery(t));
        ScrollView scroll=new ScrollView(this);scroll.addView(body);
        new AlertDialog.Builder(this).setTitle(t.name).setView(scroll).setPositiveButton(t.seasons>0?"Temporadas e episódios":"Assistir",(d,w)->{if(bulkCurrent(profile,rev))showBulkTitle(t);}).setNegativeButton("Voltar",null).show();
    }
    private interface MetadataAction{void accept(boolean replace);}
    private void metadataSettings(){
        if(!admin())return;final String profile=profileState.active;
        LinearLayout body=dialogBody();
        body.addView(text("Capas e informações por título",18,ACCENT,true));
        body.addView(text("Use seu token de leitura TMDB. A conexão é testada antes de gravar a credencial protegida. Apenas título, ano e tipo são consultados ao visualizar itens; não são enviados endereços de reprodução. O cache é local e limitado a 1.536 títulos. Resultados ambíguos não recebem capas incorretas.",14,TEXT,false));
        TextView status=text(metadata.enabled(profile)?"Ativado • conexão ainda não verificada nesta tela":"Desativado",14,ACCENT,true);body.addView(status);
        TextView counts=text("Consultando cache local…",14,MUTED,false);body.addView(counts);
        EditText token=field("Token de leitura TMDB (Bearer)",true);body.addView(token);
        body.addView(button("Obter token na conta TMDB",()->{
            try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://www.themoviedb.org/settings/api")));}
            catch(ActivityNotFoundException|SecurityException e){message("Acesse themoviedb.org/settings/api no navegador.");}
        }));
        body.addView(text("Sobre / Créditos: This product uses the TMDB API but is not endorsed or certified by TMDB.\nhttps://www.themoviedb.org",12,MUTED,false));
        ScrollView scroll=new ScrollView(this);scroll.addView(body);
        final java.util.concurrent.atomic.AtomicBoolean open=new java.util.concurrent.atomic.AtomicBoolean(true);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Capas e informações").setView(scroll).setPositiveButton("Validar e ativar",null).setNegativeButton("Fechar",null).setNeutralButton("Desativar e limpar",null).create();
        dialog.setOnDismissListener(d->{open.set(false);token.setText("");if(!isDestroyed()&&profile.equals(profileState.active))render();});
        Runnable loadCounts=()->{
            try{enqueueMetadata(()->{
                String summary;
                try{
                    MetadataHealth.Coverage c=metadata.coverage(profile);long imported=BulkCatalog.countTitles(this,profile,null);
                    summary="Catálogo importado: "+imported+" títulos\nCache local: "+c.total+" registros\nIdentificados: "+c.matched+" • Com capa: "+c.posters+"\nIdentificados sem capa: "+c.missingPoster()+" • Sem correspondência: "+c.unmatched+"\nO cache não representa a cobertura do catálogo inteiro.";
                }catch(Exception e){summary="Contagem do cache indisponível.";}
                final String report=summary;
                handler.post(()->{if(open.get()&&!isDestroyed())counts.setText(report);});
            });}catch(RejectedExecutionException e){counts.setText("Buscas ocupadas. Reabra para atualizar as contagens.");}
        };
        dialog.setOnShowListener(d->{
            Button save=dialog.getButton(AlertDialog.BUTTON_POSITIVE),close=dialog.getButton(AlertDialog.BUTTON_NEGATIVE),disable=dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            Button check=button("Testar conexão salva",()->{});check.setEnabled(metadata.enabled(profile));body.addView(check,Math.max(0,body.getChildCount()-1));
            Runnable ready=()->{
                if(open.get()){save.setEnabled(true);close.setEnabled(true);disable.setEnabled(true);check.setEnabled(metadata.enabled(profile));dialog.setCancelable(true);dialog.setCanceledOnTouchOutside(true);}
            };
            MetadataAction verify=replace->{
                if(!open.get()||!profile.equals(profileState.active)||!admin())return;
                final String candidate=replace?MetadataHealth.normalizeToken(token.getText().toString()):null;
                if(replace&&candidate==null){token.setError(MetadataHealth.State.INVALID_FORMAT.message);return;}
                save.setEnabled(false);close.setEnabled(false);disable.setEnabled(false);check.setEnabled(false);dialog.setCancelable(false);dialog.setCanceledOnTouchOutside(false);
                status.setText("Verificando conexão segura com TMDB…");token.setText("");
                // User actions take priority over queued poster cards; one worker retains the rate limit.
                try{enqueueMetadata(()->{
                    MetadataHealth.State result=replace?metadata.verifyAndEnable(profile,candidate,()->open.get()&&metadataForeground&&!Thread.currentThread().isInterrupted()):metadata.checkSaved(profile);
                    handler.post(()->{
                        if(!open.get()||isDestroyed()||!profile.equals(profileState.active))return;
                        status.setText(result.message+(replace&&result!=MetadataHealth.State.VERIFIED&&metadata.enabled(profile)?"\nA credencial anterior foi preservada.":""));
                        ready.run();loadCounts.run();
                    });
                });}catch(RejectedExecutionException e){status.setText("Buscas ocupadas. Tente novamente.");ready.run();}
            };
            save.setOnClickListener(v->verify.accept(true));check.setOnClickListener(v->verify.accept(false));
            disable.setOnClickListener(v->{
                if(!profile.equals(profileState.active)||!admin())return;
                save.setEnabled(false);close.setEnabled(false);disable.setEnabled(false);check.setEnabled(false);dialog.setCancelable(false);dialog.setCanceledOnTouchOutside(false);
                metadata.disable(profile);metadataWorker.getQueue().clear();
                try{enqueueMetadata(()->{
                    boolean ok=true;try{metadata.clear(profile);}catch(Exception e){ok=false;}
                    final boolean cleared=ok;handler.post(()->{
                        if(!open.get()||isDestroyed())return;
                        status.setText(cleared?"Integração desativada e cache limpo.":"Integração desativada; limpeza indisponível. Tente novamente.");
                        ready.run();loadCounts.run();
                    });
                });}catch(RejectedExecutionException e){status.setText("Integração desativada; limpeza pendente. Tente novamente.");ready.run();}
            });
            loadCounts.run();
        });dialog.show();
        if(dialog.getWindow()!=null)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }
    private String introKey(){
        if(current==null||qaMode||!SeriesCore.episodic(current.category))return null;
        SeriesCore.Episode ep=SeriesCore.parse(current);return ep==null?null:profileState.active+"."+ArtworkCore.series(ep.key);
    }
    private SharedPreferences introPrefs(){return getSharedPreferences("intro_intervals_v1",MODE_PRIVATE);}
    private int[] introInterval(String key){
        int start=introPrefs().getInt(key+".start",0),end=introPrefs().getInt(key+".end",IntroCore.DEFAULT_END);
        return IntroCore.valid(start,end)?new int[]{start,end}:new int[]{0,IntroCore.DEFAULT_END};
    }
    private long introTarget(){
        String key=introKey();if(key==null||player==null||pipMode||player.isCurrentMediaItemLive())return -1;
        int[] interval=introInterval(key);return IntroCore.target(player.getCurrentPosition(),player.getDuration(),player.isCurrentMediaItemSeekable(),interval[0],interval[1]);
    }
    private void refreshIntro(){
        if(skipIntroAction==null)return;long target=introTarget();skipIntroAction.setVisibility(target>=0?View.VISIBLE:View.GONE);
        if(target>=0)skipIntroAction.setContentDescription("Pular abertura manual para "+target/1000+" segundos");
    }
    private void skipIntro(){long target=introTarget();if(target<0)return;introHandled=true;cancelNext(false);player.seekTo(target);refreshIntro();message("Abertura pulada para "+target/1000+" s.");}
    private void maybeAutoIntro(){
        String key=introKey();if(key==null||player==null||pipMode||!foreground||!player.getPlayWhenReady()||player.getPlaybackState()!=Player.STATE_READY||player.isCurrentMediaItemLive())return;
        int[] interval=introInterval(key);boolean configured=introPrefs().contains(key+".start")&&introPrefs().contains(key+".end");
        long position=player.getCurrentPosition();
        if(position>interval[0]*1000L+4000L){introHandled=true;return;}
        long target=IntroCore.autoTarget(position,player.getDuration(),player.isCurrentMediaItemSeekable(),interval[0],interval[1],introPrefs().getBoolean(key+".auto",false),configured,introHandled);
        if(target>=0){introHandled=true;introAutoExecuted=true;cancelNext(false);player.seekTo(target);refreshIntro();message("Abertura pulada automaticamente.");}
    }
    private void introSettings(){
        String key=introKey();if(key==null)return;int[] interval=introInterval(key);int g=generation;
        LinearLayout body=dialogBody();body.addView(text("Intervalo manual por série. O padrão manual é 0–90 s. Marque o modo automático apenas depois de conferir o intervalo real desta série.",14,TEXT,false));
        EditText start=field("Início em segundos",false),end=field("Fim em segundos",false);
        start.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);end.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        start.setText(Integer.toString(interval[0]));end.setText(Integer.toString(interval[1]));body.addView(text("Início (s)",13,MUTED,false));body.addView(start);body.addView(text("Fim (s)",13,MUTED,false));body.addView(end);
        CheckBox auto=new CheckBox(this);auto.setText("Pular automaticamente após configurar o intervalo");auto.setTextColor(TEXT);auto.setChecked(introPrefs().getBoolean(key+".auto",false));body.addView(auto);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Abertura da série").setView(body).setPositiveButton("Salvar",null).setNegativeButton("Cancelar",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(g!=generation||!key.equals(introKey())){dialog.dismiss();return;}
            try{int a=Integer.parseInt(start.getText().toString()),b=Integer.parseInt(end.getText().toString());if(!IntroCore.valid(a,b))throw new IllegalArgumentException();
                introPrefs().edit().putInt(key+".start",a).putInt(key+".end",b).putBoolean(key+".auto",auto.isChecked()).apply();dialog.dismiss();refreshIntro();message("Intervalo de abertura salvo.");
            }catch(Exception ex){end.setError("Intervalo válido: início < fim, até 600 s.");}
        }));dialog.show();
    }
    private void settingsDialog(){
        if(switchingProfile||busy){message("Conclua a operação em andamento.");return;}
        if(!profilesReadable){message("Perfis indisponíveis. Os registros não foram alterados.");return;}
        if(profileState.restricted()){profileMenu();return;}
        LinearLayout body=dialogBody();ScrollView scroll=new ScrollView(this);scroll.addView(body);
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle("Configurações").setView(scroll).setNegativeButton("Fechar",null).create();
        settingsGroup(body,dlg,"Biblioteca",new String[]{"Adicionar fonte","Importar arquivo M3U / M3U8","Importar lista HTTPS","Importar lista extensa","Importar catálogo UltraCine","Capas e informações (TMDB)","Remover catálogo importado","Fontes a revisar"},new Runnable[]{this::addDialog,this::openFile,this::remoteDialog,this::largeDialog,this::bulkImportDialog,this::metadataSettings,this::removeBulkDialog,()->select("A revisar")});
        settingsGroup(body,dlg,"Perfis e segurança",new String[]{"Perfis e controle familiar","Exportar backup cifrado","Restaurar backup cifrado","Sincronizar aparelhos"},new Runnable[]{this::profileMenu,()->backupDialog(true),()->backupDialog(false),this::syncDialog});
        settingsGroup(body,dlg,"Reprodução",new String[]{"Modo de reprodução","Idiomas e legendas","Preferências do Player 2.0","Testes do aparelho"},new Runnable[]{this::playbackModeDialog,this::languageSettings,this::experienceSettings,this::qaDialog});
        dlg.show();
    }
    private void settingsGroup(LinearLayout body,AlertDialog dlg,String title,String[] labels,Runnable[] actions){
        TextView heading=text(title,16,ACCENT,true);heading.setPadding(0,px(13),0,px(5));body.addView(heading);
        for(int i=0;i<labels.length;i++){final Runnable action=actions[i];Button b=button(labels[i],()->{dlg.dismiss();action.run();});b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);body.addView(b,new LinearLayout.LayoutParams(-1,-2));}
    }
    private void playerOptions(){
        if(player==null)return;
        final int g=generation;
        List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        if(!radio()){labels.add("Modo de reprodução");actions.add(this::playbackModeDialog);labels.add("Qualidade");actions.add(()->trackDialog(C.TRACK_TYPE_VIDEO,"Qualidade"));labels.add("Legendas");actions.add(()->trackDialog(C.TRACK_TYPE_TEXT,"Legendas"));labels.add("Formato da imagem");actions.add(this::visionDialog);}
        labels.add("Áudio");actions.add(()->trackDialog(C.TRACK_TYPE_AUDIO,"Áudio"));labels.add("Idiomas padrão");actions.add(this::languageSettings);labels.add("Preferências do Player 2.0");actions.add(this::experienceSettings);if(channelPlayback()){labels.add("Programação do canal");actions.add(()->new AlertDialog.Builder(this).setTitle(current==null?"Programação":current.name).setMessage(current==null?"Sem canal":guideSummary(current,System.currentTimeMillis())).setPositiveButton("Fechar",null).show());}
        if(vodEntry(current)||qaMode&&!radio()){labels.add("Velocidade");actions.add(this::speedDialog);}
        if(introKey()!=null){labels.add("Configurar abertura da série");actions.add(this::introSettings);}
        new AlertDialog.Builder(this).setTitle("Ajustes do player").setItems(labels.toArray(new String[0]),(d,n)->{if(player!=null&&g==generation)actions.get(n).run();}).setNegativeButton("Fechar",null).show();
    }
    private void experienceSettings(){
        if(!profilesReadable||switchingProfile)return;final String p=profileState.active;
        String[] labels={"Próximo episódio automático: "+(PlayerExperience.autoNext(this,p)?"ligado":"desligado"),"Gestos no celular: "+(PlayerExperience.gestures(this,p)?"ligados":"desligados"),"Tamanho das legendas","Formato da imagem","Prévias locais automáticas: "+(localPreview.auto(p)?"ligadas":"desligadas")};
        new AlertDialog.Builder(this).setTitle("Player 2.0 • preferências do perfil").setItems(labels,(d,n)->{
            if(!p.equals(profileState.active))return;
            if(n==0){boolean enabled=!PlayerExperience.autoNext(this,p);PlayerExperience.setAutoNext(this,p,enabled);if(!enabled)cancelNext(false);message("Próximo episódio automático: "+(enabled?"ligado":"desligado")); }
            else if(n==1){boolean enabled=!PlayerExperience.gestures(this,p);PlayerExperience.setGestures(this,p,enabled);message("Gestos: "+(enabled?"ligados":"desligados"));}
            else if(n==2)captionSizeSettings(p);
            else if(n==4){boolean enabled=!localPreview.auto(p);localPreview.setAuto(p,enabled);message("Prévias locais automáticas: "+(enabled?"ligadas":"desligadas"));}
            else {if(player!=null&&!radio())visionDialog();else new AlertDialog.Builder(this).setTitle("Formato padrão").setSingleChoiceItems(new String[]{"Original","Preencher"},PlayerExperience.image(this,p).ordinal(),(x,i)->{PlayerExperience.setImage(this,p,PlayerExperienceCore.Image.values()[i]);x.dismiss();}).setNegativeButton("Fechar",null).show();}
        }).setNegativeButton("Fechar",null).show();
    }
    private void captionSizeSettings(String p){new AlertDialog.Builder(this).setTitle("Tamanho das legendas").setSingleChoiceItems(new String[]{"Padrão do aparelho","Pequeno","Médio","Grande"},PlayerExperience.captions(this,p).ordinal(),(d,n)->{if(p.equals(profileState.active)){PlayerExperience.setCaptions(this,p,PlayerExperienceCore.Captions.values()[n]);PlayerExperience.apply(this,p,video);}d.dismiss();}).setNegativeButton("Fechar",null).show();}
    private void languageSettings(){
        if(!profilesReadable||switchingProfile)return;
        String profile=profileState.active;
        String audio=LanguagePreferenceCore.labels(false)[LanguagePreferenceCore.index(PlaybackLanguages.get(this,profile,false),false)];
        String subtitles=LanguagePreferenceCore.labels(true)[LanguagePreferenceCore.index(PlaybackLanguages.get(this,profile,true),true)];
        new AlertDialog.Builder(this).setTitle("Idiomas e legendas")
            .setItems(new String[]{"Áudio: "+audio,"Legendas: "+subtitles},(d,n)->languageChoice(n==1,profile))
            .setNegativeButton("Fechar",null).show();
    }
    private void languageChoice(boolean subtitles,String profile){
        if(!profile.equals(profileState.active))return;
        String[] labels=LanguagePreferenceCore.labels(subtitles),codes=LanguagePreferenceCore.codes(subtitles);
        int chosen=LanguagePreferenceCore.index(PlaybackLanguages.get(this,profile,subtitles),subtitles);
        new AlertDialog.Builder(this).setTitle(subtitles?"Idioma padrão das legendas":"Idioma padrão do áudio")
            .setSingleChoiceItems(labels,chosen,(d,n)->{
                if(profile.equals(profileState.active)){
                    PlaybackLanguages.save(this,profile,subtitles,codes[n]);
                    if(player!=null)PlaybackLanguages.apply(this,profile,player);
                    message("Preferência salva neste perfil. Depende das faixas disponíveis.");
                }
                d.dismiss();
            }).setNegativeButton("Cancelar",null).show();
    }
    private void speedDialog(){
        if(player==null)return;final int g=generation;float[] speeds={.75f,1f,1.25f,1.5f,2f};String[] labels={"0,75×","Normal (1×)","1,25×","1,5×","2×"};
        int selected=1;for(int i=0;i<speeds.length;i++)if(Math.abs(player.getPlaybackParameters().speed-speeds[i])<.01f)selected=i;
        new AlertDialog.Builder(this).setTitle("Velocidade").setSingleChoiceItems(labels,selected,(d,n)->{if(player!=null&&generation==g&&(vodEntry(current)||qaMode&&!radio())){PlayerExperience.setSpeed(this,profileState.active,speeds[n]);player.setPlaybackSpeed(speeds[n]);}d.dismiss();}).setNegativeButton("Fechar",null).show();
    }
    private void playbackModeDialog(){
        PlaybackPolicy.Mode[] modes=PlaybackPolicy.Mode.values();
        String[] labels=new String[]{"Automático • adapta à fonte","Equilibrado • preferência até 1080p","Economia de dados • preferência até 480p","Início rápido • buffer inicial reduzido"};
        new AlertDialog.Builder(this).setTitle("Modo de reprodução")
            .setSingleChoiceItems(labels,PlaybackTuning.mode(this).ordinal(),(dialog,which)->{
                if(which<0||which>=modes.length)return;
                PlaybackTuning.save(this,modes[which]);dialog.dismiss();
                message("Modo "+modes[which].label+" salvo. Aplicado na próxima reprodução.");
            }).setNegativeButton("Fechar",null).show();
    }
    private void playbackDiagnostics(){
        if(player==null||activePolicy==null)return;
        Format f=player.getVideoFormat();
        String videoInfo=radio()?"Somente áudio":f==null?"Aguardando vídeo":PlaybackPolicy.videoLabel(f.width,f.height,f.bitrate);
        String state=player.getPlaybackState()==Player.STATE_BUFFERING?"Carregando":player.getPlaybackState()==Player.STATE_ENDED?"Encerrado":player.isPlaying()?"Reproduzindo":"Pausado / aguardando";
        String data="Estado: "+state+"\nVídeo: "+videoInfo+"\nPreferência de seleção: "+activePolicy.target()
            +"\nTempo até primeira imagem: "+(firstFrameMs<0?"Aguardando":firstFrameMs+" ms")
            +"\nBanda estimada: "+(estimatedBandwidth<0?"Indisponível":estimatedBandwidth/1000+" kbps")
            +"\nQuadros descartados: "+droppedFrames
            +"\nBuffer disponível: "+PlaybackPolicy.bufferSeconds(player.getTotalBufferedDuration())+" s"
            +"\nRecarregamentos de buffer: "+rebufferCount+"\nTentativas de reconexão: "+retry+" / "+RecoveryCore.MAX_ATTEMPTS+"\nReconexões executadas: "+recoveryCount+"\nEstado de recuperação: "+(recoveryIssue==RecoveryCore.Issue.NONE?"Normal":recoveryIssue.label)
            +"\nÚltimo erro: "+(lastPlayerError==0?"Nenhum":String.valueOf(lastPlayerError))
            +"\n\nOs limites de qualidade são preferências; fontes sem outra faixa podem excedê-los. Nenhum endereço, código ou senha é exibido.";
        new AlertDialog.Builder(this).setTitle("Diagnóstico de reprodução").setMessage(data).setPositiveButton("Fechar",null).show();
    }
    private void syncDialog(){
        if(busy||!admin())return;
        if(Build.VERSION.SDK_INT<26){message("Sincronização cifrada requer Android 8 ou superior.");return;}
        LinearLayout body=dialogBody();body.addView(text("Use a mesma origem HTTPS e o mesmo código no celular e na TV. O cofre recebe apenas a biblioteca criptografada (até 1 MB). A sincronização é manual, e o cofre de homologação expira após 30 dias sem atualização.",14,MUTED,false));
        EditText server=field("https://servidor-autorizado",false);server.setText(syncOrigin.isEmpty()?NativeSyncHttp.DEFAULT_ORIGIN:syncOrigin);server.setSaveEnabled(false);body.addView(server);
        EditText code=field("Código de sincronização (43 caracteres)",true);code.setText(syncCode);code.setSaveEnabled(false);code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(64)});body.addView(code);
        CheckBox show=new CheckBox(this);show.setText("Mostrar código");show.setTextColor(TEXT);show.setOnCheckedChangeListener((v,checked)->{code.setTransformationMethod(checked?null:android.text.method.PasswordTransformationMethod.getInstance());code.setSelection(code.length());});body.addView(show);
        add(body,button("Gerar novo código",()->{code.setText(NativeSyncCodec.newCode());show.setChecked(true);}));
        Button erase=button("Excluir cofre remoto",()->{});add(body,erase);
        ScrollView scroll=new ScrollView(this);scroll.addView(body);
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle("Sincronizar aparelhos").setView(scroll).setNegativeButton("Fechar",null).setNeutralButton("Receber",null).setPositiveButton("Enviar",null).create();
        dlg.setOnShowListener(d->{
            dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{if(captureSync(server,code)){dlg.dismiss();receiveSync();}});
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{if(captureSync(server,code)){dlg.dismiss();confirmSyncSend();}});
            erase.setOnClickListener(v->{if(captureSync(server,code)){dlg.dismiss();confirmSyncDelete();}});
        });dlg.show();
    }
    private boolean captureSync(EditText server,EditText code){
        String origin=NativeSyncHttp.origin(server.getText().toString());
        if(origin==null){server.setError("Informe uma origem HTTPS sem caminho, usuário ou senha.");return false;}
        String entered=code.getText().toString().trim();
        try(NativeSyncCodec.Material material=NativeSyncCodec.material(entered)){if(material.id.length()!=64)throw new IllegalArgumentException();}
        catch(Exception e){code.setError("Informe o código completo de 43 caracteres.");return false;}
        syncOrigin=origin;syncCode=entered;return true;
    }
    private String syncKey(String profile,String base,String id){return profile+"|"+base+"|"+id;}
    private String syncError(Exception e){
        if(e instanceof NativeSyncHttp.Failure)return e.getMessage();
        if(e instanceof IllegalStateException)return "Receba e revise a versão remota antes de enviar.";
        return "Não foi possível concluir a sincronização. Confira HTTPS, código, tamanho e servidor; sua biblioteca foi preservada.";
    }
    private void confirmSyncSend(){
        if(!admin()||busy)return;
        new AlertDialog.Builder(this).setTitle("Enviar biblioteca cifrada")
            .setMessage("Enviar as fontes, favoritos e progresso deste perfil para a origem informada? Use somente fontes autorizadas. O código nunca é enviado; capas, sinopses, PINs e guia não seguem. Um cofre existente só pode ser atualizado após a revisão ser recebida.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Enviar",(d,n)->sendSync()).show();
    }
    private void confirmSyncDelete(){
        if(!admin()||busy)return;
        new AlertDialog.Builder(this).setTitle("Excluir cofre remoto").setMessage("Excluir somente a cópia cifrada deste cofre no servidor? As bibliotecas locais serão preservadas. Crie um novo código antes de sincronizar novamente.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Excluir cofre",(d,n)->deleteSync()).show();
    }
    private void deleteSync(){
        if(!admin()||busy)return;
        String base=syncOrigin,secret=syncCode,profile=profileState.active;busy=true;message("Excluindo cofre remoto…");
        worker.submit(()->{
            try(NativeSyncCodec.Material material=NativeSyncCodec.material(secret)){
                String key=syncKey(profile,base,material.id);NativeSyncHttp.Remote remote=NativeSyncHttp.get(base,material);
                if(remote.revision>0)NativeSyncHttp.delete(base,material,remote.revision);
                runOnUiThread(()->{busy=false;if(!isDestroyed()&&profile.equals(profileState.active)){knownSync.remove(key);syncCode="";message("Cofre remoto ausente. A biblioteca local foi preservada.");}});
            }catch(Exception e){runOnUiThread(()->{busy=false;if(!isDestroyed())message(syncError(e));});}
        });
    }
    private void sendSync(){
        if(!admin()||busy)return;
        remember(true);String base=syncOrigin,secret=syncCode,profile=profileState.active;List<LibraryCore.Entry> snapshot=new ArrayList<>();
        for(LibraryCore.Entry e:entries)snapshot.add(NativeSyncMerge.copy(e));
        Map<String,Long> known=new HashMap<>(knownSync);busy=true;message("Enviando biblioteca criptografada…");
        worker.submit(()->{
            try(NativeSyncCodec.Material material=NativeSyncCodec.material(secret)){
                String key=syncKey(profile,base,material.id);NativeSyncHttp.Remote remote=NativeSyncHttp.get(base,material);
                long expected=NativeSyncCodec.expectedRevision(remote.revision,known.get(key));
                long written=NativeSyncHttp.put(base,material,snapshot,expected);
                runOnUiThread(()->{busy=false;if(!isDestroyed()&&profile.equals(profileState.active)){markSync(key,written);message("Cofre enviado. Revisão "+written+".");}});
            }catch(Exception e){runOnUiThread(()->{busy=false;if(!isDestroyed())message(syncError(e));});}
        });
    }
    private void receiveSync(){
        if(!admin()||busy)return;
        String base=syncOrigin,secret=syncCode,profile=profileState.active;busy=true;message("Recebendo biblioteca cifrada…");
        worker.submit(()->{
            try(NativeSyncCodec.Material material=NativeSyncCodec.material(secret)){
                String key=syncKey(profile,base,material.id);NativeSyncHttp.Remote remote=NativeSyncHttp.get(base,material);
                runOnUiThread(()->{
                    busy=false;if(isDestroyed()||!foreground||!profile.equals(profileState.active)||!admin())return;
                    if(remote.revision==0){message("Nenhum cofre encontrado. Envie a biblioteca do outro aparelho primeiro.");return;}
                    try{reviewSync(remote,key,profile);}catch(Exception e){message("A mesclagem excede o limite ou a biblioteca é inválida. Nenhuma fonte foi alterada.");}
                });
            }catch(Exception e){runOnUiThread(()->{busy=false;if(!isDestroyed())message(syncError(e));});}
        });
    }
    private void reviewSync(NativeSyncHttp.Remote remote,String key,String profile)throws IOException{
        NativeSyncMerge.Plan p=NativeSyncMerge.merge(entries,remote.rows,false);
        NativeSyncMerge.Plan states=NativeSyncMerge.merge(entries,remote.rows,true);
        new AlertDialog.Builder(this).setTitle("Revisar cofre • revisão "+remote.revision)
            .setMessage(p.added+" novas fontes • "+p.duplicates+" já cadastradas • "+p.http+" novas HTTP.\n"+states.changed+" fontes possuem favoritos/progresso diferentes.\nNenhuma fonte local será apagada. Confirme somente se possui autorização para as fontes recebidas.")
            .setNegativeButton("Cancelar",null)
            .setNeutralButton("Estado remoto",(d,n)->applySync(remote,key,profile,true))
            .setPositiveButton("Preservar local",(d,n)->applySync(remote,key,profile,false)).show();
    }
    private void applySync(NativeSyncHttp.Remote remote,String key,String profile,boolean preferRemote){
        if(busy||!profile.equals(profileState.active)||!admin())return;
        stop(false);
        try{
            NativeSyncMerge.Plan p=NativeSyncMerge.merge(entries,remote.rows,preferRemote);
            store.write(p.rows);entries.clear();entries.addAll(p.rows);invalidateCatalog();markSync(key,remote.revision);select("Todos");
            message("Sincronização concluída: "+p.added+" novas fontes, "+p.changed+" estados atualizados.");
        }catch(Exception e){message("Não foi possível salvar a mesclagem; a biblioteca anterior foi preservada.");}
    }
    private void select(String target){
        // Selecting a category is returning to the catalog, not a request to keep playing.
        if(player!=null){stop(false);message("");}
        bulkOffset=0;bulkGroup=null;bulkReturnFocus=null;bulkPendingFocus=null;filter=OnDemandCore.tab(target);selectedSeries=null;selectedSeason=0;selectedTitle=null;catalogGroup=null;visibleLimit=80;requestedCatalogFocus=null;titleParentLimit=80;seriesParentLimit=80;search.setText("");handler.removeCallbacks(refreshCatalog);search.clearFocus();render();libraryScroll.scrollTo(0,0);if(isTv)focusPrimary();
    }
    private void focusPrimary(){
        if(primaryNav==null||primaryNav.getVisibility()!=View.VISIBLE)return;
        if("Favoritos".equals(filter)&&favoritesShortcut!=null){favoritesShortcut.requestFocus();return;}
        for(Button v:primaryTabs)if(filter.equals(v.getTag())){v.requestFocus();return;}
        if(!primaryTabs.isEmpty())primaryTabs.get(0).requestFocus();
    }
    private final Runnable refreshCatalog=()->render();
    private void openEntry(LibraryCore.Entry e){openEntry(e,null);}
    private void openEntry(LibraryCore.Entry e,String returnTag){
        if(!entries.contains(e)||!OnDemandCore.allowed(e))return;
        if(vodEntry(e)){
            if(player!=null){stop(false);message("");}
            if(selectedTitle==null){titleParentLimit=visibleLimit;bulkReturnFocus=returnTag;}selectedTitle=e;visibleLimit=80;requestedCatalogFocus="detail:watch";libraryScroll.scrollTo(0,0);render();
        }else choose(e);
    }
    private void openSeries(SeriesCore.Key key){
        if(index().series(key)==null)return;
        if(player!=null){stop(false);message("");}
        boolean same=key.category.equals(filter);
        if(selectedSeries==null)seriesParentLimit=selectedTitle==null?visibleLimit:titleParentLimit;
        filter=key.category;selectedSeries=key;selectedSeason=0;selectedTitle=null;bulkReturnFocus=null;bulkPendingFocus=null;visibleLimit=80;requestedCatalogFocus="series:watch";
        if(!same){search.setText("");catalogGroup=null;}handler.removeCallbacks(refreshCatalog);search.clearFocus();libraryScroll.scrollTo(0,0);render();
    }
    private void backCatalog(){
        if(selectedTitle!=null){requestedCatalogFocus=bulkReturnFocus!=null?bulkReturnFocus:selectedTitle;bulkReturnFocus=null;selectedTitle=null;visibleLimit=titleParentLimit;}
        else if(selectedSeries!=null){requestedCatalogFocus=selectedSeries;selectedSeries=null;selectedSeason=0;visibleLimit=seriesParentLimit;}
        if(!isTv)libraryScroll.scrollTo(0,0);
        render();
    }
    private void toggleFavorite(LibraryCore.Entry e){
        if(!writable||!entries.contains(e))return;
        boolean old=e.favorite;e.favorite=!old;if(!persist())e.favorite=old;render();
    }
    private String activeArtworkId(){
        if(selectedTitle!=null&&entries.contains(selectedTitle))return ArtworkCore.entry(selectedTitle);
        if(selectedSeries!=null&&index().series(selectedSeries)!=null)return ArtworkCore.series(selectedSeries);
        return null;
    }
    private void attachPoster(Button card,String id){attachPoster(card,id,isTv?112:90,isTv?138:112);}
    private void attachPoster(Button card,String id,int maxWidth,int maxHeight){
        requestArtworkThumb(id,180,card,result->{
            android.graphics.drawable.BitmapDrawable d=new android.graphics.drawable.BitmapDrawable(getResources(),result);
            int maxW=px(maxWidth),maxH=px(maxHeight);float scale=Math.min((float)maxW/result.getWidth(),(float)maxH/result.getHeight());
            d.setBounds(0,0,Math.max(1,(int)(result.getWidth()*scale)),Math.max(1,(int)(result.getHeight()*scale)));
            card.setCompoundDrawablePadding(px(6));card.setCompoundDrawables(null,d,null,null);card.setGravity(Gravity.CENTER);
        });
    }
    private void renderArtwork(LinearLayout parent,String id){
        SecureLibrary target=store;LinearLayout detail=horizontal();detail.setGravity(Gravity.TOP);detail.setPadding(0,px(10),0,px(10));detail.setVisibility(View.GONE);
        ImageView picture=new ImageView(this);picture.setScaleType(ImageView.ScaleType.FIT_CENTER);picture.setContentDescription("Capa personalizada");picture.setVisibility(View.GONE);
        LinearLayout.LayoutParams imageLp=new LinearLayout.LayoutParams(px(isTv?150:104),px(isTv?210:150));imageLp.rightMargin=px(12);detail.addView(picture,imageLp);
        TextView synopsis=text("",15,TEXT,false);synopsis.setVisibility(View.GONE);detail.addView(synopsis,new LinearLayout.LayoutParams(0,-2,1));parent.addView(detail,new LinearLayout.LayoutParams(-1,-2));
        if(!profileState.restricted())add(parent,button("Editar capa e sinopse",()->editArtwork(id)));
        if(target==null||!target.hasArtwork(id))return;
        detail.post(()->{
            if(isDestroyed()||store!=target||!detail.isAttachedToWindow()||artworkWorker.isShutdown())return;
            artworkWorker.submit(()->{
                try{
                    ArtworkCore.Record r=target.readArtwork(id);android.graphics.Bitmap bitmap=PosterDecoder.preview(r);
                    runOnUiThread(()->{
                        if(isDestroyed()||store!=target||!detail.isAttachedToWindow()||!id.equals(activeArtworkId())){if(bitmap!=null)bitmap.recycle();return;}
                        if(bitmap!=null){picture.setImageBitmap(bitmap);picture.setVisibility(View.VISIBLE);}
                        if(!r.synopsis.isEmpty()){synopsis.setText(r.synopsis);synopsis.setVisibility(View.VISIBLE);}
                        detail.setVisibility(bitmap!=null||!r.synopsis.isEmpty()?View.VISIBLE:View.GONE);
                    });
                }catch(Exception e){runOnUiThread(()->{if(!isDestroyed()&&store==target&&detail.isAttachedToWindow()){synopsis.setText("Capa ou sinopse indisponível.");synopsis.setVisibility(View.VISIBLE);detail.setVisibility(View.VISIBLE);}});}
            });
        });
    }
    private void editArtwork(String id){
        if(busy||!admin()||!id.equals(activeArtworkId()))return;
        SecureLibrary target=store;busy=true;message("Abrindo apresentação local…");
        worker.submit(()->{
            try{
                ArtworkCore.Record record=target.readArtwork(id);
                runOnUiThread(()->{busy=false;if(!isDestroyed()&&foreground&&store==target&&id.equals(activeArtworkId())&&admin())showArtworkEditor(id,record);});
            }catch(Exception e){runOnUiThread(()->{busy=false;if(!isDestroyed())message("Não foi possível abrir os metadados; nenhuma informação foi alterada.");});}
        });
    }
    private void showArtworkEditor(String id,ArtworkCore.Record record){
        LinearLayout l=dialogBody();l.addView(text("Use uma imagem própria ou licenciada. Nenhuma imagem é baixada automaticamente.",13,MUTED,false));
        EditText synopsis=new EditText(this);synopsis.setHint("Sinopse (até 1.500 caracteres)");synopsis.setText(record.synopsis);synopsis.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        synopsis.setMinLines(3);synopsis.setMaxLines(7);synopsis.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(ArtworkCore.MAX_SYNOPSIS)});l.addView(synopsis);
        CheckBox remove=new CheckBox(this);remove.setText("Remover a capa atual");remove.setTextColor(TEXT);remove.setVisibility(record.hasPoster()?View.VISIBLE:View.GONE);l.addView(remove);
        new AlertDialog.Builder(this).setTitle("Editar capa e sinopse").setView(l).setNegativeButton("Cancelar",null)
            .setPositiveButton("Salvar",(d,n)->{if(!busy&&admin()&&id.equals(activeArtworkId()))saveArtwork(id,synopsis.getText().toString(),remove.isChecked()?null:record.poster(),null);})
            .setNeutralButton("Escolher capa",(d,n)->{
                if(busy||!admin()||!id.equals(activeArtworkId()))return;
                artworkPending=new ArtworkPending(id,profileState.active,synopsis.getText().toString());
                try{Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);intent.setType("image/*");startActivityForResult(intent,ART_PICK);}
                catch(ActivityNotFoundException|SecurityException e){artworkPending=null;message("Seletor de imagens indisponível neste aparelho.");}
            }).show();
    }
    private void saveArtwork(String id,String synopsis,byte[] existing,Uri picked){
        if(busy||!admin()||!id.equals(activeArtworkId()))return;
        SecureLibrary target=store;String profile=profileState.active;busy=true;message("Protegendo capa e sinopse…");
        worker.submit(()->{
            try{
                byte[] poster=existing;
                if(picked!=null)try(InputStream in=getContentResolver().openInputStream(picked)){poster=PosterDecoder.normalize(in);}
                ArtworkCore.Record record=new ArtworkCore.Record(synopsis,poster);
                target.writeArtwork(id,record);
                runOnUiThread(()->{busy=false;if(!isDestroyed()&&store==target&&profile.equals(profileState.active)){artworkThumbs.evictAll();render();message("Apresentação local salva.");}});
            }catch(Exception e){runOnUiThread(()->{busy=false;if(!isDestroyed())message("Não foi possível salvar. Confira o formato, tamanho da imagem e espaço local; os dados anteriores foram preservados.");});}
        });
    }
    private void renderTitle(LibraryCore.Entry e){
        add(catalog,button("‹ Voltar",this::backCatalog));
        LinearLayout hero=new LinearLayout(this);hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(px(14),px(16),px(14),px(16));
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff193a54,0xff101b29});bg.setCornerRadius(dp(18));hero.setBackground(bg);
        catalog.addView(hero,new LinearLayout.LayoutParams(-1,-2));
        hero.addView(text(CatalogPresentation.category(e.category),13,ACCENT,true));
        hero.addView(text(e.name,isTv?28:22,TEXT,true));
        if(OpenCatalog.illustration(e)>=0&&!store.hasArtwork(ArtworkCore.entry(e))){
            ImageView poster=new ImageView(this);poster.setScaleType(ImageView.ScaleType.CENTER_CROP);poster.setContentDescription("Ilustração UltraCine");
            try(java.io.InputStream in=getAssets().open("posters/poster-"+OpenCatalog.illustration(e)+".jpg")){poster.setImageBitmap(android.graphics.BitmapFactory.decodeStream(in));hero.addView(poster,new LinearLayout.LayoutParams(-1,px(isTv?230:155)));hero.addView(text("Ilustração UltraCine • não é a capa oficial",11,MUTED,false));}catch(Exception ignored){}
        }
        OpenCatalog.Work openWork=OpenCatalog.work(e);
        if(openWork!=null)hero.addView(text(openWork.synopsis,14,MUTED,false));
        else if(!e.group.isEmpty())hero.addView(text(e.group,13,MUTED,false));
        if(e.position>0){long mins=e.position/60000;hero.addView(text("Retomar de "+mins+" min",14,MUTED,false));}
        if(LibraryCore.cleartext(e.url))hero.addView(text("Fonte HTTP • conexão sem criptografia",14,MUTED,false));
        LinearLayout actions=scrollingRow(hero);
        add(actions,anchor(primaryButton(e.position>0?"Continuar assistindo":"Assistir",()->{if(entries.contains(e))choose(e);}),"detail:watch"));
        if(e.position>0)add(actions,button("Recomeçar",()->{if(entries.contains(e))choose(e,0);}));
        add(actions,anchor(button(e.favorite?"★ Remover dos favoritos":"☆ Favoritar",()->toggleFavorite(e)),"detail:favorite"));
        if(openWork!=null){hero.addView(text(openWork.credit+" • "+openWork.license+" • sem alterações",12,MUTED,false));
            add(hero,button("Créditos e licença",()->{
                TextView links=text(openWork.credit+"\n"+openWork.license+"\n"+openWork.licenseUrl+"\n"+openWork.source,14,TEXT,false);links.setPadding(px(20),px(12),px(20),px(12));android.text.util.Linkify.addLinks(links,android.text.util.Linkify.WEB_URLS);new AlertDialog.Builder(this).setTitle("Créditos • "+e.name).setView(links).setPositiveButton("Fechar",null).show();
            }));}
        renderArtwork(hero,ArtworkCore.entry(e));
        if(openWork==null)appendMetadata(hero,entryMetadataQuery(e),!store.hasArtwork(ArtworkCore.entry(e)));
        appendLocalPreview(hero,entryMetadataQuery(e));
        SeriesCore.Episode ep=SeriesCore.parse(e);
        if(BulkCatalog.imported(e)&&bulkAvailable()&&SeriesCore.episodic(e.category)){
            add(hero,anchor(button("Todas as temporadas e episódios",()->showBulkForEntry(e)),"detail:all-episodes"));
        }else if(ep!=null){
            SeriesCore.Series series=index().series(ep.key);
            if(series!=null)add(hero,button("Temporadas e episódios",()->openSeries(ep.key)));
            LibraryCore.Entry next=LibraryCore.nextEpisode(e,entries);
            if(next!=null)add(hero,button("Próximo episódio",()->openEntry(next)));
        }
        
    }
    private void renderSeriesDetail(SeriesCore.Series series){
        add(catalog,anchor(button("Séries".equals(series.key.category)?"‹ Todas as séries":"‹ Voltar para "+CatalogPresentation.category(series.key.category),this::backCatalog),"series:back"));
        catalog.addView(text(series.title,27,TEXT,true));if(!series.group.isEmpty())catalog.addView(text(series.group,13,MUTED,false));
        LibraryCore.Entry resume=series.resume();if(resume!=null)add(catalog,anchor(primaryButton(resume.position>0?"Continuar assistindo":"Assistir episódio disponível",()->{if(entries.contains(resume))choose(resume);}),"series:watch"));
        else catalog.addView(text("Selecione o episódio desejado.",14,MUTED,false));
        renderArtwork(catalog,ArtworkCore.series(series.key));
        MetadataCore.Query meta=new MetadataCore.Query(series.title,true,ArtworkCore.series(series.key));
        appendMetadata(catalog,meta,!store.hasArtwork(ArtworkCore.series(series.key)));
        appendLocalPreview(catalog,meta);
        if(series.seasons.size()>1){
            LinearLayout seasons=scrollingRow(catalog);
            Button all=anchor(button("Todas",()->{selectedSeason=0;visibleLimit=80;render();}),"season:0");all.setSelected(selectedSeason==0);add(seasons,all);
            for(int season:series.seasons){Button b=anchor(button("Temporada "+season,()->{selectedSeason=season;visibleLimit=80;render();}),"season:"+season);b.setSelected(selectedSeason==season);add(seasons,b);}
        }else if(!series.seasons.isEmpty())catalog.addView(text("Temporada "+series.seasons.iterator().next(),16,TEXT,true));
        List<LibraryCore.Entry> episodeRows=series.entries(selectedSeason);
        catalog.addView(text(episodeRows.size()+" episódios",14,MUTED,false));appendRows(episodeRows,visibleLimit);
    }
    private void catalogGroupDialog(){
        final String active=filter;List<String> groups=index().groups(active);String[] labels=new String[groups.size()+1];labels[0]="Todos os grupos";
        for(int n=0;n<groups.size();n++)labels[n+1]=groups.get(n).isEmpty()?"Sem grupo":groups.get(n);
        new AlertDialog.Builder(this).setTitle("Grupos de "+active).setItems(labels,(d,n)->{
            if(!active.equals(filter))return;catalogGroup=n==0?null:groups.get(n-1);visibleLimit=80;render();libraryScroll.scrollTo(0,0);if(isTv&&groupButton!=null)groupButton.requestFocus();
        }).setNegativeButton("Fechar",null).show();
    }
    private void renderCatalogControls(int count){
        boolean multipleGroups=catalogGroup!=null||index().groups(filter).size()>1;
        if(!multipleGroups&&count<2)return;
        LinearLayout controls=scrollingRow(catalog);
        groupButton=button(catalogGroup==null?"Todos os grupos":"Grupo: "+(catalogGroup.isEmpty()?"Sem grupo":LibraryCore.truncate(catalogGroup,28)),this::catalogGroupDialog);if(multipleGroups)add(controls,groupButton);
        sortButton=button(catalogFavoritesFirst?"Favoritos primeiro":"Ordem A–Z",()->{catalogFavoritesFirst=!catalogFavoritesFirst;visibleLimit=80;render();if(isTv&&sortButton!=null)sortButton.requestFocus();});if(count>1)add(controls,sortButton);
    }
    private void render(){
        if(catalog==null)return;
        View focused=getCurrentFocus();boolean hadCatalogFocus=inCatalog(focused);
        Object target=requestedCatalogFocus!=null?requestedCatalogFocus:hadCatalogFocus?focused.getTag():null;
        boolean requested=requestedCatalogFocus!=null;
        requestedCatalogFocus=null;
        renderContents();renderBulkAfter();
        if(isTv&&!fullscreen&&!pipMode&&(requested||hadCatalogFocus)){
            boolean restored=restoreCatalogFocus(target);
            if(!restored&&selectedTitle==null&&selectedSeries==null&&target instanceof String&&((String)target).startsWith("bulk:"))bulkPendingFocus=(String)target;
            if(!restored&&!(selectedTitle!=null&&restoreCatalogFocus("detail:watch"))&&!(selectedSeries!=null&&(restoreCatalogFocus("series:watch")||restoreCatalogFocus("series:back"))))focusPrimary();
        }
    }
    private void loadHomeArt(ImageView image,LibraryCore.Entry entry,int size){
        SecureLibrary target=store;String id=ArtworkCore.entry(entry);
        if(target!=null&&target.hasArtwork(id)){requestArtworkThumb(id,size,image,image::setImageBitmap);return;}
        int illustration=OpenCatalog.illustration(entry);
        if(illustration>=0)try(java.io.InputStream in=getAssets().open("posters/poster-"+illustration+".jpg")){image.setImageBitmap(android.graphics.BitmapFactory.decodeStream(in));}catch(Exception ignored){}
        else if(OpenCatalog.work(entry)==null)requestMetadata(image,entryMetadataQuery(entry),r->{if(r.poster!=null)image.setImageBitmap(r.poster);},false);
    }
    private FrameLayout homeArtCard(LibraryCore.Entry e,int pixels){
        FrameLayout frame=new FrameLayout(this);int color="Doramas".equals(e.category)?0xff382b48:"Animes".equals(e.category)?0xff273d58:"Infantil".equals(e.category)?0xff234741:0xff1c374a;
        frame.setBackground(glass(color,0x77678da8,1,13));frame.setClipToOutline(true);
        ImageView image=new ImageView(this);image.setScaleType(ImageView.ScaleType.CENTER_CROP);image.setAlpha(.9f);image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);frame.addView(image,new FrameLayout.LayoutParams(-1,-1));loadHomeArt(image,e,pixels);
        return frame;
    }
    private GradientDrawable homeShade(boolean focused){
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x00070d14,0x4709101a,0xea080e18});d.setCornerRadius(dp(13));if(focused)d.setStroke(px(3),ACCENT);return d;
    }
    private void homeShelf(String heading,List<LibraryCore.Entry> rows,boolean resume){
        TextView label=text(heading,isTv?21:18,TEXT,true);label.setPadding(px(4),px(12),px(4),px(5));catalog.addView(label);
        LinearLayout shelf=scrollingRow(catalog);shelf.setGravity(Gravity.TOP);
        int width=isTv?Math.max(148,Math.min(230,(getResources().getConfiguration().screenWidthDp-2*edgePadding()-32)/5)):Math.max(138,Math.min(184,(getResources().getConfiguration().screenWidthDp-2*edgePadding()-14)/2));
        int height=Math.round(width*0.63f);
        for(LibraryCore.Entry e:rows){
            String title=e.name;
            if(resume)title+="\nRetomar de "+Math.max(1,e.position/60000)+" min";
            FrameLayout frame=homeArtCard(e,320);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(px(width),px(height));lp.setMargins(px(4),px(2),px(4),px(4));shelf.addView(frame,lp);
            Button b=anchor(button(title,()->openEntry(e)),e);b.setAllCaps(false);b.setGravity(Gravity.BOTTOM|Gravity.START);b.setMaxLines(3);b.setEllipsize(TextUtils.TruncateAt.END);b.setTextSize(isTv?16:13);b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);int progress=resume?OnDemandCore.progress(e):-1;
            b.setPadding(px(9),px(5),px(9),px(progress>=0?14:8));b.setContentDescription(title.replace('\n',' '));
            StateListDrawable states=new StateListDrawable();states.addState(new int[]{android.R.attr.state_focused},homeShade(true));states.addState(new int[]{android.R.attr.state_pressed},homeShade(true));states.addState(new int[]{},homeShade(false));b.setBackground(states);frame.addView(b,new FrameLayout.LayoutParams(-1,-1));
            if(progress>=0){ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);bar.setMax(100);bar.setProgress(progress);bar.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff3a4d5e));bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);FrameLayout.LayoutParams bp=new FrameLayout.LayoutParams(-1,px(4),Gravity.BOTTOM);bp.setMargins(px(9),0,px(9),px(6));frame.addView(bar,bp);}
        }
    }
    private void homeFeature(LibraryCore.Entry e){
        FrameLayout hero=homeArtCard(e,720);
        int height=isTv?Math.min(248,Math.max(192,getResources().getConfiguration().screenHeightDp/3)):206;
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,px(height));hp.setMargins(px(4),0,px(4),px(5));catalog.addView(hero,hp);
        View shade=new View(this);shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0xf009111a,0xb209111a,0x1009111a}));hero.addView(shade,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout copy=new LinearLayout(this);copy.setOrientation(LinearLayout.VERTICAL);copy.setGravity(Gravity.CENTER_VERTICAL);copy.setPadding(px(16),px(8),px(14),px(8));
        FrameLayout.LayoutParams cp=new FrameLayout.LayoutParams(isTv?px(Math.min(510,getResources().getConfiguration().screenWidthDp/2)):-1,-1,Gravity.LEFT);hero.addView(copy,cp);
        TextView name=text(e.name,isTv?32:25,TEXT,true);name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);copy.addView(name);
        TextView category=text(CatalogPresentation.category(e.category)+(OpenCatalog.illustration(e)>=0?"  ·  Ilustração":""),isTv?15:13,MUTED,false);copy.addView(category);
        LinearLayout actions=horizontal();copy.addView(actions,new LinearLayout.LayoutParams(-1,-2));
        add(actions,anchor(primaryButton("Assistir",()->choose(e)),"home:play"));add(actions,anchor(button("Detalhes",()->openEntry(e)),"home:detail"));
    }
    private boolean bundledLoading=false;
    private boolean offerCatalogSetup(){return !bundledLoading&&profilesReadable&&writable&&ProfileCore.mayManageSources(profileState)&&!bulkAvailable();}
    private void renderCatalogSetup(){
        LinearLayout notice=new LinearLayout(this);notice.setOrientation(LinearLayout.VERTICAL);notice.setPadding(px(12),px(9),px(12),px(9));notice.setBackground(glass(0xff172638,0xff42566d,1,11));
        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,-2);np.setMargins(px(4),px(4),px(4),px(9));catalog.addView(notice,np);
        notice.addView(text("Seu catálogo ainda não foi importado",16,TEXT,true));
        notice.addView(text("Importe seu arquivo .ucatalog para ver seus filmes, séries e demais títulos.",13,MUTED,false));
        Button importButton=anchor(primaryButton("Importar meu catálogo",this::bulkImportDialog),"catalog:setup");notice.addView(importButton,new LinearLayout.LayoutParams(-1,-2));
    }
    private void renderHome(){
        List<LibraryCore.Entry> resume=OnDemandCore.resume(entries,8),suggested=OnDemandCore.suggested(entries,12),recent=OnDemandCore.recent(entries,8);
        boolean imported=bulkAvailable();if(bundledLoading)catalog.addView(text("Preparando seu catálogo privado…",16,ACCENT,true));else if(offerCatalogSetup())renderCatalogSetup();LibraryCore.Entry feature=imported?null:OnDemandCore.featured(entries);
        recent.removeIf(resume::contains);suggested.removeIf(e->resume.contains(e)||recent.contains(e)||(imported&&BulkCatalog.imported(e)));
        if(feature!=null&&!resume.contains(feature)&&!recent.contains(feature)){homeFeature(feature);suggested.remove(feature);}
        if(!resume.isEmpty()){homeShelf("Continuar assistindo",resume,true);if(OnDemandCore.resume(entries,9).size()>8)add(catalog,button("Ver todos em andamento",()->select("Continuar")));}
        homeImportedInsertAt=catalog.getChildCount();
        if(!suggested.isEmpty())homeShelf(imported?"Outras sugestões da biblioteca":"Sugestões para você",suggested,false);
        if(!recent.isEmpty())homeShelf("Assistidos recentemente",recent,false);
        if(resume.isEmpty()&&suggested.isEmpty()&&recent.isEmpty()&&feature==null&&!bulkAvailable())catalog.addView(text("Nenhum vídeo neste perfil. Importe fontes autorizadas nas configurações.",14,MUTED,false));
    }
    private void renderContents(){
        updateProfileLabel();
        if(selectedTitle!=null&&!entries.contains(selectedTitle))selectedTitle=null;
        SeriesCore.Series open=selectedSeries==null?null:index().series(selectedSeries);
        if(open==null)selectedSeries=null;
        boolean detail=selectedTitle!=null||open!=null;boolean home=OnDemandCore.HOME.equals(filter);boolean emptyLive=liveWorkspace()&&index().groups("TV ao vivo").isEmpty();
        if(!fullscreen&&!pipMode)arrangeWorkspace();
        if(!fullscreen&&!pipMode){search.setVisibility(detail||home||emptyLive?View.GONE:View.VISIBLE);filterScroll.setVisibility(View.GONE);sectionHead.setVisibility(detail||home||emptyLive?View.GONE:View.VISIBLE);}
        for(Button v:primaryTabs){boolean active=filter.equals(v.getTag());bStyle(v,active);v.setSelected(active);}
        if(favoritesShortcut!=null){boolean active="Favoritos".equals(filter);favoritesShortcut.setSelected(active);bStyle(favoritesShortcut,active);}
        guideLabels.clear();shownSources.clear();liveGuideInfo=null;groupButton=null;sortButton=null;catalog.removeAllViews();
        if(selectedTitle!=null){renderTitle(selectedTitle);return;}
        if(open!=null){renderSeriesDetail(open);return;}
        if(home){renderHome();return;}
        sectionTitle.setText("Todos".equals(filter)?"Busca geral":"Favoritos".equals(filter)?"Favoritos":CatalogPresentation.category(filter));
        search.setHint(filter.equals("Agenda")?"Buscar programação":filter.equals("TV ao vivo")?"Buscar canal…":"Buscar título, grupo ou episódio");
        if(filter.equals("Agenda")){renderAgenda();return;}
        if((BulkCatalog.CATEGORIES.contains(filter)||"Todos".equals(filter))&&offerCatalogSetup())renderCatalogSetup();
        if(emptyLive){
            LinearLayout welcome=new LinearLayout(this);welcome.setOrientation(LinearLayout.VERTICAL);welcome.setPadding(px(18),px(20),px(18),px(20));welcome.setBackground(shape(0xff101e30,0xff34475b,1));
            catalog.addView(welcome,new LinearLayout.LayoutParams(-1,-2));
            welcome.addView(text("TV ao vivo",isTv?26:22,TEXT,true));
            if(profileState.restricted())welcome.addView(text("Peça ao responsável para adicionar canais a este perfil.",15,MUTED,false));
            else {welcome.addView(text("Adicione canais para começar a assistir.",15,MUTED,false));add(welcome,anchor(primaryButton("Carregar lista oficial • Brasil",this::officialDialog),"live:import"));}
            return;
        }
        boolean live=filter.equals("TV ao vivo"),groups=!live&&!filter.equals("Favoritos")&&!filter.equals("Continuar");
        List<LibraryCore.Entry> rows=index().search(filter,search.getText().toString(),groups?catalogGroup:live?liveGroup:null,groups||live,live?liveFavoritesFirst:groups&&catalogFavoritesFirst);
        if(live){if(liveView.equals("Favoritos"))rows=RecentCore.favorites(rows);else if(liveView.equals("Recentes"))rows=RecentCore.channels(rows,null,System.currentTimeMillis());}
        if(bulkAvailable()&&(BulkCatalog.CATEGORIES.contains(filter)||"Todos".equals(filter))){rows=new ArrayList<>(rows);rows.removeIf(BulkCatalog::imported);}

        List<LibraryCore.Entry> visible=new ArrayList<>();
        for(ChannelGroupCore.Group g:ChannelGroupCore.group(rows)){LibraryCore.Entry rep=g.representative(current);visible.add(rep);if(g.sources.size()>1)shownSources.put(rep,g.sources);}
        rows=visible;
        if(live)renderLiveControls();else if(groups&&!SeriesCore.episodic(filter))renderCatalogControls(rows.size());
        total.setText(CatalogPresentation.count(rows.size(),live?"canal":"título",live?"canais":"títulos"));
        for(int i=0;i<filters.getChildCount();i++){View v=filters.getChildAt(i);if(v instanceof Button)bStyle((Button)v,((Button)v).getText().toString().equals(filter));}
        if(rows.isEmpty()){if(SeriesCore.episodic(filter)&&catalogGroup!=null)renderCatalogControls(0);if(!bulkAvailable()||(!BulkCatalog.CATEGORIES.contains(filter)&&!"Todos".equals(filter)))catalog.addView(text(live?"Nenhum canal nesta seleção.":"Nenhum título nesta categoria.",16,MUTED,false));return;}
        if(SeriesCore.episodic(filter)){
            SeriesCore.Catalog grouped=index().seriesMatching(rows);
            total.setText(CatalogPresentation.count(grouped.series.size()+grouped.ungrouped.size(),"título","títulos"));renderCatalogControls(grouped.series.size()+grouped.ungrouped.size());
            List<SeriesCore.Series> collection=new ArrayList<>(grouped.series);
            if(catalogFavoritesFirst)Collections.sort(collection,(a,b)->Boolean.compare(!a.hasFavorite(),!b.hasFavorite()));
            int shown=Math.min(collection.size(),visibleLimit);List<Button> posters=new ArrayList<>();
            for(int i=0;i<shown;i++){
                SeriesCore.Series series=collection.get(i);
                Button group=anchor(posterButton(CatalogPresentation.seriesLabel(series.title,series.seasons.size(),series.episodes.size()),()->openSeries(series.key),series.episodes.get(0).entry,ArtworkCore.series(series.key)),series.key);posters.add(group);
            }
            int remaining=Math.max(0,visibleLimit-shown);int other=Math.min(remaining,grouped.ungrouped.size());
            for(int i=0;i<other;i++){LibraryCore.Entry e=grouped.ungrouped.get(i);if(vodEntry(e))posters.add(anchor(posterButton(e.name,()->openEntry(e),e,ArtworkCore.entry(e)),e));else appendEntryRow(e);}appendPosterButtons(posters);
            if(shown<collection.size()||other<grouped.ungrouped.size())add(catalog,button("Mostrar mais",()->{visibleLimit+=80;render();}));
            return;
        }
        appendRows(rows,visibleLimit);
    }
    private void appendRows(List<LibraryCore.Entry> rows,int limit){
        int until=Math.min(rows.size(),limit);if(posterSection()){
            Map<String,List<LibraryCore.Entry>> sections=CatalogPresentation.posterSections(rows,catalogGroup==null);
            int left=limit;
            for(Map.Entry<String,List<LibraryCore.Entry>> section:sections.entrySet()){
                if(left<=0)break;
                if(sections.size()>1){TextView heading=text(section.getKey(),17,TEXT,true);heading.setPadding(px(3),px(10),0,px(5));catalog.addView(heading);}
                List<Button> posters=new ArrayList<>();
                for(LibraryCore.Entry e:section.getValue()){if(left--<=0)break;if(vodEntry(e))posters.add(anchor(posterButton(e.name,()->openEntry(e),e,ArtworkCore.entry(e)),e));else{appendPosterButtons(posters);posters.clear();appendEntryRow(e);}}
                appendPosterButtons(posters);
            }
        }else for(int i=0;i<until;i++)appendEntryRow(rows.get(i));
        if(rows.size()>until)add(catalog,button("Mostrar mais",()->{visibleLimit+=80;render();}));
    }
    private void appendEntryRow(LibraryCore.Entry e){
        LinearLayout row=horizontal();row.setPadding(px(3),px(3),px(3),px(3));
        LinearLayout.LayoutParams line=new LinearLayout.LayoutParams(-1,-2);line.bottomMargin=px(5);row.setBackground(shape(0xff111c29,0,0));
        boolean details=vodEntry(e);
        List<LibraryCore.Entry> alternatives=shownSources.get(e);
        boolean grouped=alternatives!=null&&alternatives.size()>1;
        String label=(details?"":e.position>0?"▶ Continuar: ":"▶ ")+e.name+(grouped?"":LibraryCore.cleartext(e.url)?" • HTTP":"");
        Button play=anchor(button(label,()->{if(grouped)sourceChoice(alternatives,"Escolher fonte",this::openEntry);else openEntry(e);}),e);
        if(grouped)play.setContentDescription(e.name+" • "+alternatives.size()+" fontes");
        play.setSelected(e==current);play.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);play.setSingleLine(true);play.setEllipsize(TextUtils.TruncateAt.END);
        if(LibraryCore.live(e)){
            LinearLayout info=new LinearLayout(this);info.setOrientation(LinearLayout.VERTICAL);info.addView(play,new LinearLayout.LayoutParams(-1,-2));
            if(grouped){TextView versions=text(alternatives.size()+" fontes disponíveis na biblioteca",12,ACCENT,false);versions.setPadding(px(8),0,px(8),px(2));info.addView(versions);}
            TextView schedule=text(guideSummary(e,System.currentTimeMillis()),12,MUTED,false);schedule.setPadding(px(8),px(4),px(8),px(3));schedule.setMaxLines(3);schedule.setEllipsize(TextUtils.TruncateAt.END);info.addView(schedule);
            guideLabels.put(schedule,e);schedule.setVisibility(guide.programmeCount==0?View.GONE:View.VISIBLE);row.addView(info,new LinearLayout.LayoutParams(0,-2,1));
        }else row.addView(play,new LinearLayout.LayoutParams(0,-2,1));
        boolean anyFavorite=e.favorite;if(grouped)for(LibraryCore.Entry source:alternatives)if(source.favorite){anyFavorite=true;break;}final boolean favorite=anyFavorite;
        Button star=anchor(button(favorite?"★":"☆",()->{if(grouped)sourceChoice(alternatives,"Favoritos por fonte",this::toggleFavorite);else toggleFavorite(e);}),new FocusAnchor("favorite",e));star.setContentDescription(grouped?"Favoritos por fonte":favorite?"Remover dos favoritos":"Adicionar aos favoritos");add(row,star);
        Button more=anchor(button("···",()->{if(grouped)sourceChoice(alternatives,"Gerenciar fonte",this::entryMenu);else entryMenu(e);}),new FocusAnchor("more",e));more.setContentDescription("Gerenciar "+e.name);add(row,more);catalog.addView(row,line);
    }
    private interface SourceAction {void accept(LibraryCore.Entry entry);}
    private void sourceChoice(List<LibraryCore.Entry> choices,String title,SourceAction action){
        List<LibraryCore.Entry> available=new ArrayList<>();for(LibraryCore.Entry e:choices)if(entries.contains(e)&&OnDemandCore.allowed(e))available.add(e);
        if(available.isEmpty()){message("Nenhuma fonte disponível nesta seleção.");return;}
        if(available.size()==1){action.accept(available.get(0));return;}
        String profile=profileState.active;String[] labels=new String[available.size()];
        for(int i=0;i<labels.length;i++)labels[i]=ChannelGroupCore.label(available.get(i),i)+(available.get(i)==current?" • atual":"");
        new AlertDialog.Builder(this).setTitle(title+" • "+available.get(0).name).setItems(labels,(d,n)->{
            if(!switchingProfile&&profile.equals(profileState.active)&&entries.contains(available.get(n)))action.accept(available.get(n));
        }).setNegativeButton("Cancelar",null).show();
    }
    private void renderAgenda(){
        long now=System.currentTimeMillis();
        LinearLayout options=scrollingRow(catalog);
        for(String mode:new String[]{"Todos","Agora","Esportes"}){
            Button b=button(mode,()->{agendaMode=mode;visibleLimit=80;render();});b.setSelected(mode.equals(agendaMode));add(options,b);
        }
        add(options,button("Atualizar horários",this::render));
        if(!profileState.restricted())add(options,button("Importar guia",this::guideDialog));
        List<AgendaCore.Event> events=AgendaCore.list(entries,guide,now,agendaMode,search.getText().toString());
        total.setText(CatalogPresentation.count(events.size(),"programa","programas"));
        if(events.isEmpty()){catalog.addView(text(guide.programmeCount==0?(profileState.restricted()?"Nenhuma programação disponível neste perfil.":"Importe um guia XMLTV autorizado para montar a agenda."):"Não há programas correspondentes nos seus canais.",16,MUTED,false));return;}
        int limit=Math.min(visibleLimit,events.size());
        for(int k=0;k<limit;k++){
            AgendaCore.Event event=events.get(k);GuideCore.Programme p=event.programme;
            LinearLayout row=horizontal();row.setBackground(shape(0xff111c29,0,0));row.setPadding(px(8),px(8),px(8),px(8));
            LinearLayout detail=new LinearLayout(this);detail.setOrientation(LinearLayout.VERTICAL);
            detail.addView(text((event.active(now)?"AGORA • ":"")+guideTime(p.start)+" – "+guideTime(p.end),12,event.active(now)?ACCENT:MUTED,true));
            TextView heading=text(p.title,17,TEXT,true);heading.setMaxLines(2);heading.setEllipsize(TextUtils.TruncateAt.END);detail.addView(heading);
            TextView channel=text(event.channel.name,13,MUTED,false);channel.setMaxLines(1);channel.setEllipsize(TextUtils.TruncateAt.END);detail.addView(channel);
            row.addView(detail,new LinearLayout.LayoutParams(0,-2,1));add(row,button("Abrir canal",()->choose(event.channel)));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=px(5);catalog.addView(row,lp);
        }
        if(events.size()>limit)add(catalog,button("Mostrar mais",()->{visibleLimit+=80;render();}));
    }
    private void bStyle(Button b,boolean active){b.setTextColor(active?ACCENT:TEXT);}
    private void message(String s){if(status!=null){status.setText(s);status.setVisibility(!fullscreen&&!pipMode&&!s.isEmpty()?View.VISIBLE:View.GONE);}if(playerStatus!=null){boolean important=!s.equals("Reproduzindo");playerStatus.setText(important?s:"");playerStatus.setVisibility(fullscreen&&!pipMode&&important&&!s.isEmpty()?View.VISIBLE:View.GONE);}if(playerControls!=null)updateVodControls();}
    private boolean persist(){
        if(!writable)return false;
        try{store.write(entries);return true;}catch(Exception ex){message("Falha ao salvar. A cópia anterior foi preservada.");return false;}
    }
    private boolean admin(){if(switchingProfile||!profilesReadable||!ProfileCore.mayManageSources(profileState)){message("Este perfil não permite administrar fontes.");return false;}if(!writable){message("Alterações bloqueadas: biblioteca indisponível.");return false;}return true;}
    private void entryMenu(LibraryCore.Entry e){
        if(switchingProfile)return;
        String[] choices=profileState.restricted()?(LibraryCore.live(e)?new String[]{"Reproduzir desde o início","Ver programação"}:new String[]{"Reproduzir desde o início"}):
            (LibraryCore.live(e)?new String[]{"Reproduzir desde o início","Ver programação","Vincular ID do guia","Remover da biblioteca"}:new String[]{"Reproduzir desde o início","Remover da biblioteca"});
        new AlertDialog.Builder(this).setTitle(e.name).setItems(choices,(d,n)->{
            if(n==0){choose(e,0);}
            else if(LibraryCore.live(e)&&n==1){programmeDialog(e);}
            else if(LibraryCore.live(e)&&n==2){channelIdDialog(e);}
            else if(admin())new AlertDialog.Builder(this).setMessage("Remover esta fonte e seu progresso local? A apresentação local será removida se nenhuma outra fonte a utilizar.").setNegativeButton("Cancelar",null)
                .setPositiveButton("Remover",(x,y)->{
                    if(current==e)stop(true);int i=entries.indexOf(e);if(i<0)return;entries.remove(i);
                    if(!persist())entries.add(i,e);else removeUnusedArtwork(e);
                    invalidateCatalog();render();
                }).show();
        }).show();
    }
    private void removeUnusedArtwork(LibraryCore.Entry removed){
        if(!"Filmes".equals(removed.category)&&!"Séries".equals(removed.category))return;
        SecureLibrary target=store;String id=ArtworkCore.entry(removed);
        if(!target.hasArtwork(id))return;
        for(LibraryCore.Entry entry:entries)if(("Filmes".equals(entry.category)||"Séries".equals(entry.category))&&id.equals(ArtworkCore.entry(entry)))return;
        worker.submit(()->{try{target.writeArtwork(id,ArtworkCore.empty());}catch(Exception e){runOnUiThread(()->{if(!isDestroyed()&&store==target)message("Fonte removida; a limpeza da apresentação local não foi concluída.");});}});
    }
    private EditText field(String hint,boolean secret){
        EditText e=new EditText(this);e.setSingleLine(true);e.setHint(hint);
        if(secret)e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return e;
    }
    private LinearLayout dialogBody(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);l.setPadding(px(20),px(8),px(20),px(8));return l;}
    private Spinner spinner(String[] values){Spinner s=new Spinner(this);ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,values);s.setAdapter(a);return s;}
    private void addDialog(){
        if(!admin())return;
        LinearLayout l=dialogBody();EditText name=field("Nome",false),url=field("Endereço HTTP ou HTTPS",true);
        Spinner cat=spinner(new String[]{"Filmes","Séries","Infantil","Animes","Doramas","A revisar"});
        Spinner fmt=spinner(new String[]{"Automático","HLS","DASH","Arquivo"});l.addView(name);l.addView(url);l.addView(cat);l.addView(fmt);
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle("Adicionar fonte autorizada").setView(l).setNegativeButton("Cancelar",null).setPositiveButton("Revisar",null).create();
        dlg.setOnShowListener(d->dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String u=LibraryCore.source(url.getText().toString().trim(),null);
            if(u==null){url.setError("Endereço inválido ou contém credenciais embutidas.");return;}
            String chosen=new String[]{"auto","hls","dash","file"}[fmt.getSelectedItemPosition()];
            String label=name.getText().toString().trim();if(label.isEmpty())label="Transmissão";
            dlg.dismiss();review(Collections.singletonList(new LibraryCore.Entry(LibraryCore.truncate(label,200),u,"",(String)cat.getSelectedItem(),chosen,"")));
        }));dlg.show();
    }
    private static char[] secret(EditText field){
        char[] chars=new char[field.length()];field.getText().getChars(0,field.length(),chars,0);return chars;
    }
    private void clearBackupPass(){
        if(pendingBackupPass!=null){Arrays.fill(pendingBackupPass,'\0');pendingBackupPass=null;}
    }
    private void backupDialog(boolean export){
        if(!admin()||busy)return;
        if(Build.VERSION.SDK_INT<26){message("Backup cifrado requer Android 8 ou superior.");return;}
        LinearLayout body=dialogBody();
        TextView note=text(export?"O arquivo protege fontes, favoritos e progresso. Guarde a frase de recuperação; não podemos recuperá-la.":"A restauração adiciona somente fontes novas. Os registros existentes não são substituídos.",14,MUTED,false);
        body.addView(note);
        EditText pass=field("Frase de recuperação (12 a 128 caracteres)",true);pass.setSaveEnabled(false);pass.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);body.addView(pass);
        EditText confirm=export?field("Repita a frase de recuperação",true):null;if(confirm!=null){confirm.setSaveEnabled(false);confirm.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);body.addView(confirm);}
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle(export?"Exportar backup cifrado":"Restaurar backup cifrado").setView(body)
            .setNegativeButton("Cancelar",null).setPositiveButton("Escolher arquivo",null).create();
        dlg.setOnShowListener(d->{
            if(dlg.getWindow()!=null)dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                char[] entered=secret(pass),again=confirm==null?null:secret(confirm);
                boolean nonblank=false;for(char c:entered){if(!Character.isWhitespace(c)){nonblank=true;break;}}
                if(entered.length<12||entered.length>128||!nonblank||again!=null&&!Arrays.equals(entered,again)){
                    Arrays.fill(entered,'\0');if(again!=null)Arrays.fill(again,'\0');
                    pass.setError("Use 12 a 128 caracteres; as frases devem coincidir.");return;
                }
                if(again!=null)Arrays.fill(again,'\0');
                clearBackupPass();pendingBackupPass=entered;dlg.dismiss();
                try{
                    Intent intent=new Intent(export?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);intent.setType(export?"application/octet-stream":"*/*");
                    if(export)intent.putExtra(Intent.EXTRA_TITLE,"UltraCine-backup.utvb");
                    startActivityForResult(intent,export?BACKUP_EXPORT:BACKUP_IMPORT);
                }catch(ActivityNotFoundException ex){clearBackupPass();message("Seletor de arquivos indisponível neste aparelho.");}
            });
        });
        dlg.setOnDismissListener(d->{pass.setText("");if(confirm!=null)confirm.setText("");});dlg.show();
    }
    private void handleBackup(int req,int result,Intent data){
        char[] pass=pendingBackupPass;pendingBackupPass=null;
        if(pass==null){if(result==RESULT_OK)message("Abra novamente a função de backup.");return;}
        if(result!=RESULT_OK||data==null||data.getData()==null||busy||!admin()||Build.VERSION.SDK_INT<26){Arrays.fill(pass,'\0');return;}
        Uri uri=data.getData();boolean export=req==BACKUP_EXPORT;
        final ArrayList<LibraryCore.Entry> snapshot=new ArrayList<>();
        if(export){
            remember(true);
            for(LibraryCore.Entry e:entries){LibraryCore.Entry copy=new LibraryCore.Entry(e.name,e.url,e.group,e.category,e.format,e.batch,e.tvgId);copy.favorite=e.favorite;copy.position=e.position;snapshot.add(copy);}
        }
        busy=true;message(export?"Protegendo backup…":"Verificando backup…");
        worker.submit(()->{
            try{
                if(export){
                    byte[] sealed=BackupCodec.seal(snapshot,pass);
                    try(OutputStream out=getContentResolver().openOutputStream(uri,"w")){
                        if(out==null)throw new IOException("Destino indisponível.");out.write(sealed);out.flush();
                    }
                    runOnUiThread(()->{busy=false;message("Backup cifrado salvo. Guarde a frase de recuperação.");});
                }else{
                    List<LibraryCore.Entry> restored;
                    try(InputStream in=getContentResolver().openInputStream(uri)){restored=BackupCodec.open(BackupCodec.read(in),pass);}
                    runOnUiThread(()->{busy=false;if(!isFinishing()&&!isDestroyed()&&foreground)review(restored);else message("Restauração interrompida; revise novamente.");});
                }
            }catch(Exception ex){
                runOnUiThread(()->{busy=false;message(export?"Não foi possível salvar o backup. O arquivo selecionado pode estar incompleto; a biblioteca foi preservada.":"Backup inválido, frase incorreta ou arquivo inacessível. Nenhum registro foi alterado.");});
            }finally{Arrays.fill(pass,'\0');}
        });
    }
    private void openFile(){openFile(false);}
    private void openFile(boolean official){
        if(!admin()||busy)return;
        try{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");pendingPickerProfile=profileState.active;startActivityForResult(i,official?OFFICIAL_PICK:PICK);}
        catch(ActivityNotFoundException|SecurityException ex){pendingPickerProfile=null;message("Seletor de arquivos indisponível nesta TV. Use lista HTTPS.");}
    }
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(req==BACKUP_EXPORT||req==BACKUP_IMPORT){handleBackup(req,result,data);return;}
        if(req==PREVIEW_PICK){
            String profile=previewPickerProfile;MetadataCore.Query query=previewPickerQuery;View owner=previewPickerOwner;
            previewPickerProfile=null;previewPickerQuery=null;previewPickerOwner=null;
            if(result==RESULT_OK&&data!=null&&query!=null&&owner!=null&&owner.isAttachedToWindow()&&profileState.active.equals(profile)&&admin()&&!busy){
                if(localPreview.save(profile,query,data.getData(),data.getFlags())){render();message("Prévia local salva.");}
                else message("Escolha um MP4, WebM ou MKV com permissão persistente de leitura.");
            }return;
        }
        if(req==ART_PICK){
            ArtworkPending pending=artworkPending;artworkPending=null;
            if(pending!=null&&result==RESULT_OK&&data!=null&&data.getData()!=null&&pending.profile.equals(profileState.active)&&pending.id.equals(activeArtworkId())&&admin()&&!busy)saveArtwork(pending.id,pending.synopsis,null,data.getData());
            return;
        }
        if(req==PICK||req==OFFICIAL_PICK||req==GUIDE_PICK||req==LARGE_PICK||req==BULK_PICK){
            String owner=pendingPickerProfile;pendingPickerProfile=null;
            if(!profileState.active.equals(owner)){if(result==RESULT_OK)message("Importação cancelada: reabra no perfil atual.");return;}
        }
        if(req==BULK_PICK){if(result==RESULT_OK&&data!=null&&data.getData()!=null&&admin()&&!busy)importBulk(data.getData());return;}
        if(req==LARGE_PICK){
            String cat=largeCategory,query=largeQuery;boolean allow=largeAllowHttp;
            largeCategory=null;largeQuery=null;largeAllowHttp=false;
            if(result==RESULT_OK&&data!=null&&data.getData()!=null&&admin()&&!busy&&cat!=null)scanLarge(data.getData(),cat,query,allow);
            return;
        }
        if(req==GUIDE_PICK){
            if(result==RESULT_OK&&data!=null&&data.getData()!=null&&!busy){
                Uri uri=data.getData();guideImport(()->{try(InputStream in=getContentResolver().openInputStream(uri)){return GuideCore.parse(in);}},null);
            }return;
        }
        if((req==PICK||req==OFFICIAL_PICK)&&result==RESULT_OK&&data!=null&&data.getData()!=null&&admin()&&!busy){
            Uri uri=data.getData();boolean official=req==OFFICIAL_PICK;importAsync(()->{try(InputStream in=getContentResolver().openInputStream(uri)){String value=readBounded(in);return official?LibraryCore.officialBrazil(value,LibraryCore.OFFICIAL_BR):LibraryCore.parse(value,null);}},official);
        }
    }

    private boolean bulkAvailable(){return profilesReadable&&!profileState.restricted()&&BulkCatalog.available(this,profileState.active);}
    private boolean bulkCurrent(String p,int revision){return !isDestroyed()&&!isFinishing()&&bulkAvailable()&&p.equals(profileState.active)&&revision==bulkRevision;}
    private void renderBulkAfter(){
        final int ticket=++bulkGeneration;
        boolean home=OnDemandCore.HOME.equals(filter),global="Todos".equals(filter);
        if(fullscreen||pipMode||selectedTitle!=null||selectedSeries!=null||!bulkAvailable()||(!home&&!global&&!BulkCatalog.CATEGORIES.contains(filter)))return;
        final String p=profileState.active,cat=home||global?null:filter,q=search.getText().toString(),group=global?null:bulkGroup;final int offset=bulkOffset,revision=bulkRevision;
        final Set<String> homeHistory=new HashSet<>();if(home)for(LibraryCore.Entry e:entries)if(BulkCatalog.imported(e)&&(e.position>0||e.lastPlayed>0))try{homeHistory.add(ArtworkCore.entry(e));}catch(IllegalArgumentException ignored){}
        if(!home){total.setText("Biblioteca + catálogo local");search.setHint(global?"Buscar em todas as categorias":"Buscar título");}

        final LinearLayout section=new LinearLayout(this);section.setOrientation(LinearLayout.VERTICAL);
        TextView heading=text(home?"Explore o catálogo":global?"Resultados do catálogo importado":"Catálogo importado",18,TEXT,true);heading.setPadding(px(6),px(16),px(6),px(8));section.addView(heading);if(home)catalog.addView(section,Math.min(homeImportedInsertAt,catalog.getChildCount()));else catalog.addView(section,0);
        if(!home&&!global){Button groups=anchor(button(group==null?"Todas as categorias internas":"Categoria: "+LibraryCore.truncate(group,40),()->showBulkGroups(cat)), "bulk:groups");groups.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);section.addView(groups,new LinearLayout.LayoutParams(-1,-2));}
        if(global&&q.trim().isEmpty()){section.addView(text("Digite um título para pesquisar filmes, séries, desenhos, animes e doramas.",14,MUTED,false));return;}
        TextView loading=text("Carregando…",14,MUTED,false);section.addView(loading);
        bulkWorker.execute(()->{
            List<BulkCatalog.Title> result;boolean error=false;long count=-1;
            try{result=home?BulkCatalog.suggestions(this,p):BulkCatalog.search(this,p,cat,group,q,offset,BulkCatalog.PAGE+1);if(home)result.removeIf(t->t.artworkId!=null&&homeHistory.contains(t.artworkId));if(!global)count=BulkCatalog.countTitles(this,p,cat);}catch(Exception ex){result=Collections.emptyList();error=true;}
            final List<BulkCatalog.Title> titles=result;final boolean failed=error;final long titleCount=count;
            handler.post(()->{if(ticket!=bulkGeneration||!bulkCurrent(p,revision)||section.getParent()!=catalog)return;
                section.removeView(loading);
                if(failed){section.addView(text("Catálogo indisponível. Reimporte o arquivo nas configurações.",14,MUTED,false));return;}
                if(titleCount>=0){String label=java.text.NumberFormat.getIntegerInstance(new Locale("pt","BR")).format(titleCount)+(titleCount==1?" título cadastrado":" títulos cadastrados");TextView summary=text(label,13,MUTED,false);summary.setPadding(px(6),0,px(6),px(6));section.addView(summary,1);}
                int n=Math.min(titles.size(),BulkCatalog.PAGE);int cols=columns();
                for(int i=0;i<n;i+=cols){LinearLayout row=horizontal();section.addView(row,new LinearLayout.LayoutParams(-1,-2));
                    for(int j=i;j<Math.min(n,i+cols);j++){BulkCatalog.Title t=titles.get(j);FrameLayout card=bulkCard(t,home||global);
                        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,px(isTv?132:118),1);lp.setMargins(px(4),px(4),px(4),px(4));row.addView(card,lp);
                    }for(int j=Math.min(n,i+cols);j<i+cols;j++)row.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));
                }
                if(n==0)section.addView(text(home?"Explore as categorias para encontrar mais títulos.":"Nenhum resultado no catálogo importado.",14,MUTED,false));
                if(isTv&&bulkPendingFocus!=null){String pending=bulkPendingFocus;bulkPendingFocus=null;restoreCatalogFocus(pending);}
                if(!home&&(offset>0||titles.size()>BulkCatalog.PAGE)){LinearLayout nav=horizontal();section.addView(nav);if(offset>0)add(nav,button("Página anterior",()->{bulkOffset=Math.max(0,offset-BulkCatalog.PAGE);render();libraryScroll.scrollTo(0,0);}));if(titles.size()>BulkCatalog.PAGE)add(nav,button("Próxima página",()->{bulkOffset=offset+BulkCatalog.PAGE;render();libraryScroll.scrollTo(0,0);}));}
            });
        });
    }
    private GradientDrawable bulkCardBackground(String category,boolean focused){
        int color="Doramas".equals(category)?0xff382b48:"Animes".equals(category)?0xff273d58:"Infantil".equals(category)?0xff234741:"Séries".equals(category)?0xff2b3558:0xff1c374a;
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{color,0xff111c2c,0xff0b1421});d.setCornerRadius(dp(13));d.setStroke(px(focused?3:1),focused?ACCENT:0x77678da8);return d;
    }
    private FrameLayout bulkCard(BulkCatalog.Title title,boolean showCategory){
        String name=title.label()+(showCategory?"\n"+CatalogPresentation.category(title.category):"");
        Button b=anchor(button(name,()->showBulkPresentation(title)),"bulk:"+title.id);b.setGravity(Gravity.BOTTOM|Gravity.START);b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);b.setPadding(px(10),px(8),px(10),px(10));b.setMaxLines(4);b.setEllipsize(TextUtils.TruncateAt.END);
        int split=name.indexOf('\n');if(split>=0){android.text.SpannableString label=new android.text.SpannableString(name);label.setSpan(new android.text.style.RelativeSizeSpan(.82f),split+1,name.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);label.setSpan(new android.text.style.ForegroundColorSpan(MUTED),split+1,name.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);b.setText(label);}
        StateListDrawable bg=new StateListDrawable();bg.addState(new int[]{android.R.attr.state_focused},bulkCardBackground(title.category,true));bg.addState(new int[]{android.R.attr.state_pressed},bulkCardBackground(title.category,true));bg.addState(new int[]{},bulkCardBackground(title.category,false));b.setBackground(bg);
        FrameLayout frame=new FrameLayout(this);frame.setBackground(bulkCardBackground(title.category,false));frame.setClipToOutline(true);
        ImageView picture=new ImageView(this);picture.setScaleType(ImageView.ScaleType.CENTER_CROP);picture.setAlpha(.9f);picture.setTag("bulk-art:"+title.id);picture.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        frame.addView(picture,new FrameLayout.LayoutParams(-1,-1));frame.addView(b,new FrameLayout.LayoutParams(-1,-1));
        ThumbSink poster=bitmap->{
            picture.setImageBitmap(bitmap);StateListDrawable shade=new StateListDrawable();
            shade.addState(new int[]{android.R.attr.state_focused},homeShade(true));shade.addState(new int[]{android.R.attr.state_pressed},homeShade(true));shade.addState(new int[]{},homeShade(false));b.setBackground(shade);
        };
        if(title.artworkId!=null&&store.hasArtwork(title.artworkId))requestArtworkThumb(title.artworkId,320,picture,poster);
        else requestMetadata(picture,bulkMetadataQuery(title),r->{if(r.poster!=null)poster.accept(r.poster);},false);
        return frame;
    }
    private void showBulkGroups(String category){
        final String p=profileState.active;final int rev=bulkRevision;
        bulkWorker.execute(()->{try{List<BulkCatalog.Group> groups=BulkCatalog.groups(this,p,category);handler.post(()->{
            if(!bulkCurrent(p,rev)||!category.equals(filter))return;
            String[] labels=new String[groups.size()+1];labels[0]="Todas";for(int i=0;i<groups.size();i++){BulkCatalog.Group g=groups.get(i);labels[i+1]=(g.name==null||g.name.isEmpty()?"Sem grupo":g.name)+" · "+g.count;}
            new AlertDialog.Builder(this).setTitle("Categorias internas").setItems(labels,(d,w)->{if(bulkCurrent(p,rev)&&category.equals(filter)){bulkGroup=w==0?null:groups.get(w-1).name;bulkOffset=0;render();libraryScroll.scrollTo(0,0);}}).setNegativeButton("Voltar",null).show();
        });}catch(Exception ex){handler.post(()->{if(bulkCurrent(p,rev))message("Categorias indisponíveis.");});}});
    }
    private void showBulkForEntry(LibraryCore.Entry e){
        if(!bulkAvailable()||busy||selectedTitle!=e)return;
        final String p=profileState.active;final int rev=bulkRevision;
        bulkWorker.execute(()->{try{
            BulkCatalog.Located found=BulkCatalog.locate(this,p,e);
            handler.post(()->{if(!bulkCurrent(p,rev)||selectedTitle!=e)return;if(found==null){message("Episódios não encontrados no catálogo atual.");return;}showBulkTitle(found.title);});
        }catch(Exception ex){handler.post(()->{if(bulkCurrent(p,rev)&&selectedTitle==e)message("Episódios indisponíveis.");});}});
    }
    private void showBulkTitle(BulkCatalog.Title t){
        if(!bulkAvailable()||busy)return;final String p=profileState.active;final int rev=bulkRevision,ticket=bulkGeneration;
        bulkWorker.execute(()->{try{
            List<Integer> seasons=BulkCatalog.seasons(this,p,t.id);
            List<BulkCatalog.Item> items=seasons.size()==1&&seasons.get(0)==0?BulkCatalog.items(this,p,t.id,0,0,1):Collections.emptyList();
            handler.post(()->{if(ticket!=bulkGeneration||!bulkCurrent(p,rev))return;
                if(!items.isEmpty()){chooseBulkItem(t,items.get(0));return;}
                if(seasons.isEmpty()){message("Nenhuma fonte neste título.");return;}
                if(seasons.size()==1){showBulkEpisodes(t,seasons.get(0),0);return;}
                String[] labels=new String[seasons.size()];for(int i=0;i<labels.length;i++)labels[i]=seasons.get(i)==0?"Sem numeração":"Temporada "+seasons.get(i);
                new AlertDialog.Builder(this).setTitle(t.name).setItems(labels,(d,w)->{if(bulkCurrent(p,rev))showBulkEpisodes(t,seasons.get(w),0);}).setNegativeButton("Voltar",null).show();
            });
        }catch(Exception ex){handler.post(()->{if(bulkCurrent(p,rev))message("Não foi possível abrir o título.");});}});
    }
    private void showBulkEpisodes(BulkCatalog.Title t,int season,int offset){
        final String p=profileState.active;final int rev=bulkRevision,ticket=bulkGeneration;
        bulkWorker.execute(()->{try{
            List<BulkCatalog.Item> items=BulkCatalog.items(this,p,t.id,season,offset,BulkCatalog.PAGE+1);
            handler.post(()->{if(ticket!=bulkGeneration||!bulkCurrent(p,rev))return;
                List<String> labels=new ArrayList<>();int n=Math.min(items.size(),BulkCatalog.PAGE);
                if(offset>0)labels.add("‹ Página anterior");for(int i=0;i<n;i++)labels.add(items.get(i).label());if(items.size()>BulkCatalog.PAGE)labels.add("Próxima página ›");
                new AlertDialog.Builder(this).setTitle(t.name+" · Temporada "+season).setItems(labels.toArray(new String[0]),(d,w)->{
                    if(!bulkCurrent(p,rev))return;if(offset>0&&w==0){showBulkEpisodes(t,season,Math.max(0,offset-BulkCatalog.PAGE));return;}
                    int i=w-(offset>0?1:0);if(i==n){showBulkEpisodes(t,season,offset+BulkCatalog.PAGE);return;}chooseBulkItem(t,items.get(i));
                }).setNegativeButton("Voltar",null).show();
            });
        }catch(Exception ex){handler.post(()->{if(bulkCurrent(p,rev))message("Episódios indisponíveis.");});}});
    }
    private void chooseBulkItem(BulkCatalog.Title title,BulkCatalog.Item item){
        if(!admin()||busy)return;final String p=profileState.active;final int rev=bulkRevision,ticket=bulkGeneration;
        bulkWorker.execute(()->{try{
            LibraryCore.Entry chosen=item.entry(title);
            handler.post(()->{if(ticket!=bulkGeneration||!bulkCurrent(p,rev)||!admin()||busy)return;
                LibraryCore.Entry actual=materializeBulk(chosen);if(actual!=null)openEntry(actual,"bulk:"+title.id);
            });
        }catch(Exception ex){handler.post(()->{if(bulkCurrent(p,rev))message("Fonte incompatível ou inválida.");});}});
    }
    private static final String CATALOG_MIME="application/vnd.ultracine.catalog";
    private static boolean catalogContentUri(Uri uri){return uri!=null&&"content".equals(uri.getScheme())&&uri.getAuthority()!=null&&!uri.getAuthority().isEmpty();}
    private void bulkImportDialog(){
        if(!admin()||busy||pendingPickerProfile!=null||offeredCatalogImport!=null)return;
        new AlertDialog.Builder(this).setTitle("Importar catálogo UltraCine").setMessage("Selecione um arquivo .ucatalog de fontes autorizadas. Se a TV não tiver seletor de arquivos, compartilhe o arquivo .ucatalog pelo gerenciador de arquivos e escolha UltraCine. O catálogo fica privado no perfil, sem sincronização. HTTP exige confirmação de reprodução. A biblioteca e os favoritos serão preservados.")
        .setPositiveButton("Escolher arquivo",(d,w)->chooseBulkFile()).setNegativeButton("Cancelar",null).show();
    }
    private void chooseBulkFile(){
        if(!admin()||busy||pendingPickerProfile!=null||offeredCatalogImport!=null)return;
        pendingPickerProfile=profileState.active;
        for(String action:new String[]{Intent.ACTION_OPEN_DOCUMENT,Intent.ACTION_GET_CONTENT}){
            try{
                Intent i=new Intent(action);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");
                startActivityForResult(i,BULK_PICK);return;
            }catch(ActivityNotFoundException|SecurityException ignored){}
        }
        pendingPickerProfile=null;
        message("Sem seletor de arquivos. Compartilhe o .ucatalog de um gerenciador de arquivos para UltraCine.");
    }
    private void handleSharedCatalog(Intent intent){
        if(intent==null)return;
        String action=intent.getAction(),type=intent.getType();
        if(!Intent.ACTION_SEND.equals(action)&&!Intent.ACTION_VIEW.equals(action))return;
        boolean custom=CATALOG_MIME.equals(type);
        if(!custom&&(!Intent.ACTION_SEND.equals(action)||!("application/zip".equals(type)||"application/octet-stream".equals(type))))return;
        Uri uri;
        try{
            Object value=Intent.ACTION_SEND.equals(action)?intent.getParcelableExtra(Intent.EXTRA_STREAM):intent.getData();
            if(!(value instanceof Uri))return;uri=(Uri)value;
        }catch(RuntimeException ex){return;}
        if(!catalogContentUri(uri)||!admin()||busy||pendingPickerProfile!=null||pendingBackupPass!=null||artworkPending!=null||offeredCatalogImport!=null||player!=null||pipMode)return;
        final String owner=profileState.active;
        final AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Importar catálogo compartilhado?")
            .setMessage("Confirme apenas se você reconhece o arquivo .ucatalog e tem autorização para as fontes. O catálogo atual será substituído SOMENTE se o novo arquivo for validado. Favoritos, histórico e biblioteca serão preservados. Nenhuma transmissão será acessada.")
            .setNegativeButton("Cancelar",null)
            .setPositiveButton("Importar",(d,w)->{if(owner.equals(profileState.active)&&admin()&&!busy&&pendingPickerProfile==null)importBulk(uri,!custom);}).create();
        offeredCatalogImport=dialog;dialog.setOnDismissListener(d->{if(offeredCatalogImport==dialog)offeredCatalogImport=null;});dialog.show();
    }
    private boolean hasCatalogName(Uri uri){
        try(android.database.Cursor c=getContentResolver().query(uri,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c==null||!c.moveToFirst())return false;
            String name=c.getString(0);return name!=null&&name.length()<=255&&name.toLowerCase(Locale.ROOT).endsWith(".ucatalog");
        }catch(RuntimeException ex){return false;}
    }
    private void importBulk(Uri uri){importBulk(uri,false);}
    private void importBulk(Uri uri,boolean checkName){
        if(!catalogContentUri(uri)||!admin()||busy)return;
        final String p=profileState.active;busy=true;message("Validando catálogo local…");
        worker.execute(()->{try{
            if(checkName&&!hasCatalogName(uri))throw new IOException("Extensão inválida");
            BulkCatalog.Stats st;
            try(InputStream input=getContentResolver().openInputStream(uri)){
                if(input==null)throw new IOException("Arquivo indisponível");st=BulkCatalog.install(this,p,input);
            }
            handler.post(()->{if(isDestroyed())return;busy=false;bulkRevision++;select(OnDemandCore.HOME);message("Catálogo importado: "+st.titles+" títulos · "+st.items+" fontes.");});
        }catch(Exception ex){handler.post(()->{if(isDestroyed())return;busy=false;message("Arquivo inválido ou incompatível. O catálogo anterior foi preservado.");});}});
    }
    boolean qaCatalogImportOffered(){return offeredCatalogImport!=null&&offeredCatalogImport.isShowing();}
    void qaConfirmSharedCatalog(boolean accept){if(qaCatalogImportOffered())offeredCatalogImport.getButton(accept?AlertDialog.BUTTON_POSITIVE:AlertDialog.BUTTON_NEGATIVE).performClick();}
    boolean qaCatalogImportBusy(){return busy;}
    private void removeBulkDialog(){
        if(!admin()||busy||!bulkAvailable())return;
        new AlertDialog.Builder(this).setTitle("Remover catálogo importado?").setMessage("A biblioteca, as fontes já escolhidas, os favoritos e o histórico permanecerão.")
        .setPositiveButton("Remover",(d,w)->{try{BulkCatalog.remove(this,profileState.active);bulkRevision++;bulkOffset=0;render();message("Catálogo removido.");}catch(Exception ex){message("Não foi possível remover o catálogo.");}}).setNegativeButton("Cancelar",null).show();
    }

    private void largeDialog(){
        if(!admin()||busy)return;
        if(entries.size()>=LibraryCore.MAX_ITEMS){message("Biblioteca cheia. Remova fontes que não usa.");return;}
        LinearLayout l=dialogBody();l.addView(text("Selecione uma categoria ou pesquise nomes. Até 1.000 fontes por lote, em arquivos M3U de até 200 MB.",14,MUTED,false));
        String[] groups={"Todos","Filmes","Séries","Infantil","Animes","Doramas","A revisar"};
        Spinner category=new Spinner(this);category.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,groups));l.addView(category);
        EditText query=field("Nome ou grupo (opcional)",false);l.addView(query);
        CheckBox http=new CheckBox(this);http.setText("Incluir HTTP autorizado (sem criptografia)");http.setTextColor(TEXT);http.setChecked(false);l.addView(http);
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle("Importar lista extensa").setView(l).setNegativeButton("Cancelar",null).setPositiveButton("Escolher arquivo",null).create();
        dlg.setOnShowListener(d->dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String chosen=groups[category.getSelectedItemPosition()],q=query.getText().toString().trim();
            if(chosen.equals("Todos")&&q.isEmpty()){query.setError("Informe um nome/grupo ou uma categoria.");return;}
            if(!admin()||busy)return;
            largeCategory=chosen;largeQuery=q;largeAllowHttp=http.isChecked();pendingPickerProfile=profileState.active;
            try{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");startActivityForResult(i,LARGE_PICK);dlg.dismiss();}
            catch(ActivityNotFoundException|SecurityException ex){pendingPickerProfile=null;largeCategory=null;largeQuery=null;largeAllowHttp=false;message("Seletor de arquivos indisponível nesta TV.");}
        }));dlg.show();
    }
    private void scanLarge(Uri uri,String category,String query,boolean allow){
        int limit=Math.min(LargePlaylistCore.MAX_BATCH,LibraryCore.MAX_ITEMS-entries.size());if(limit<=0){message("Biblioteca cheia.");return;}
        List<LibraryCore.Entry> snapshot=new ArrayList<>(entries);String profile=profileState.active;busy=true;message("Lendo e filtrando o arquivo… nenhuma transmissão será acessada.");
        worker.submit(()->{
            try{
                LargePlaylistCore.Result result;
                try(InputStream in=getContentResolver().openInputStream(uri)){result=LargePlaylistCore.scan(in,category,query,allow,limit,snapshot);}
                runOnUiThread(()->{
                    busy=false;if(isDestroyed()||isFinishing()||!foreground||!profile.equals(profileState.active)||!admin())return;
                    String report="Registros lidos: "+result.total+"\nHTTPS: "+result.https+" • HTTP: "+result.http+" • Inválidos: "+result.invalid+"\nCorrespondências: "+result.matched+" • Duplicatas encontradas: "+result.duplicates+"\nFora do lote: "+result.omitted+"\nNovas fontes selecionadas: "+result.rows.size();
                    AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("Resultado da leitura local").setMessage(report+(allow?"\nHTTP exige confirmação antes de cada reprodução.":"\nFontes HTTP não foram selecionadas.")).setNegativeButton("Fechar",null);
                    if(!result.rows.isEmpty())dialog.setPositiveButton("Revisar lote",(d,n)->{if(profile.equals(profileState.active)&&admin())review(result.rows);});dialog.show();
                });
            }catch(Exception e){runOnUiThread(()->{busy=false;if(!isDestroyed())message("Não foi possível ler a lista extensa. Confira o formato M3U UTF-8, os limites e o arquivo; nenhuma fonte foi alterada.");});}
        });
    }
    private List<LibraryCore.Entry> fetchOfficial() throws Exception{
        String url=LibraryCore.OFFICIAL_BR;
        for(int hops=0;hops<=4;hops++){
            if(!LibraryCore.officialProviderUrl(url))throw new IOException("Redirecionamento recusado");
            HttpURLConnection con=(HttpURLConnection)new URL(url).openConnection();con.setConnectTimeout(12000);con.setReadTimeout(12000);con.setInstanceFollowRedirects(false);con.setUseCaches(false);
            try{
                int code=con.getResponseCode();
                if(code>=300&&code<400){String loc=con.getHeaderField("Location");if(loc==null)throw new IOException("Redirecionamento inválido");url=new java.net.URI(url).resolve(loc).toString();continue;}
                if(code!=200)throw new IOException("Lista indisponível");
                try(InputStream in=con.getInputStream()){List<LibraryCore.Entry> list=LibraryCore.officialBrazil(readBounded(in),url);if(list.isEmpty())throw new IOException("Sem fontes HTTPS válidas");return list;}
            }finally{con.disconnect();}
        }throw new IOException("Muitos redirecionamentos");
    }
    private void officialDialog(){
        if(!admin()||busy)return;
        LinearLayout body=dialogBody();
        body.addView(text("M3U.CL • lista Brasil\nConsulta somente o catálogo HTTPS. Nenhuma transmissão é testada ou iniciada e nenhuma fonte é removida.",14,MUTED,false));
        boolean enabled=refreshEnabled();
        long last=refreshPrefs().getLong(refreshKey("last"),0);
        long success=refreshPrefs().getLong(refreshKey("success"),0);
        boolean failed=refreshPrefs().getBoolean(refreshKey("failed"),false);
        body.addView(text("Consulta automática: "+(enabled?"ativada":"desativada")+(last>0?"\nÚltima tentativa: "+guideTime(last)+(failed?" • indisponível":""):"\nAinda não consultada")+(success>0?"\nÚltima consulta concluída: "+guideTime(success):""),13,ACCENT,true));
        ScrollView scroll=new ScrollView(this);scroll.addView(body);
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle("Lista oficial • Brasil").setView(scroll).setNegativeButton("Fechar",null).create();
        if(!pendingOfficial.isEmpty()){
            int count=LibraryCore.plan(entries,pendingOfficial).fresh.size();
            if(count>0)add(body,primaryButton("Revisar "+count+" novas fontes",()->{dlg.dismiss();List<LibraryCore.Entry> snapshot=pendingOfficial;review(snapshot,true);}));
            else pendingOfficial=Collections.emptyList();
        }
        add(body,button("Consultar agora",()->{dlg.dismiss();checkOfficial(true);}));
        add(body,button("Importar arquivo BR.m3u",()->{dlg.dismiss();openFile(true);}));
        add(body,button(enabled?"Desativar consulta automática":"Ativar consulta automática (24 h)",()->{
            dlg.dismiss();if(!canRefresh())return;
            if(enabled){refreshPrefs().edit().putBoolean(refreshKey("enabled"),false).apply();pendingOfficial=Collections.emptyList();message("Consulta automática desativada.");}
            else new AlertDialog.Builder(this).setTitle("Consultar lista automaticamente?")
                .setMessage("Quando o UltraCine estiver aberto e o player parado, consultar somente a lista pública do M3U.CL a cada 24 horas. Não envia a biblioteca, não abre canais e não importa sem sua revisão. Você pode desativar a qualquer momento.")
                .setNegativeButton("Cancelar",null).setPositiveButton("Ativar",(d,n)->{if(canRefresh()){refreshPrefs().edit().putBoolean(refreshKey("enabled"),true).apply();checkOfficial(false);}}).show();
        }));
        dlg.show();
    }
    private void checkOfficial(boolean manual){
        if(!canRefresh()||busy||!foreground)return;
        long now=System.currentTimeMillis(),last=refreshPrefs().getLong(refreshKey("last"),0);
        if(!manual&&!OfficialRefreshCore.due(refreshEnabled(),last,now,refreshPrefs().getBoolean(refreshKey("failed"),false),foreground,player==null&&!fullscreen&&!pipMode&&hasWindowFocus()&&pendingPickerProfile==null&&pendingBackupPass==null&&artworkPending==null,!pendingOfficial.isEmpty(),canRefresh()))return;
        String profile=profileState.active;refreshPrefs().edit().putLong(refreshKey("last"),now).apply();
        busy=true;if(manual)message("Consultando lista Brasil…");
        worker.submit(()->{
            try{List<LibraryCore.Entry> read=fetchOfficial();runOnUiThread(()->{
                busy=false;if(isDestroyed()||isFinishing()||!profile.equals(profileState.active)||!canRefresh())return;
                refreshPrefs().edit().putBoolean(refreshKey("failed"),false).putLong(refreshKey("success"),System.currentTimeMillis()).apply();
                LibraryCore.Plan plan=LibraryCore.plan(entries,read);
                pendingOfficial=plan.fresh.isEmpty()?Collections.emptyList():read;
                if(manual&&foreground){if(!pendingOfficial.isEmpty()){List<LibraryCore.Entry> snapshot=pendingOfficial;review(snapshot,true);}else message("Lista Brasil consultada. Nenhuma fonte nova.");}
                else if(foreground&&player==null)message(plan.fresh.isEmpty()?"Lista Brasil consultada. Nenhuma fonte nova.":plan.fresh.size()+" novas fontes para revisar em Configurações • Lista Brasil.");
            });}catch(Exception ex){runOnUiThread(()->{busy=false;if(!isDestroyed()&&profile.equals(profileState.active))refreshPrefs().edit().putBoolean(refreshKey("failed"),true).apply();if(!isDestroyed()&&foreground&&(manual||player==null))message("Lista Brasil indisponível. Biblioteca preservada. Tente novamente ou importe o arquivo M3U.");});}
        });
    }
    private void remoteDialog(){
        if(!admin()||busy)return;
        EditText url=field("https://…/lista.m3u",true);LinearLayout l=dialogBody();l.addView(url);
        AlertDialog dlg=new AlertDialog.Builder(this).setTitle("Revisar lista autorizada HTTPS").setView(l).setNegativeButton("Cancelar",null).setPositiveButton("Consultar",null).create();
        dlg.setOnShowListener(d->dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String u=LibraryCore.source(url.getText().toString().trim(),null);
            if(u==null||LibraryCore.cleartext(u)){url.setError("Use HTTPS. Listas HTTP podem ser importadas por arquivo.");return;}
            dlg.dismiss();importAsync(()->{
                HttpURLConnection con=(HttpURLConnection)new URL(u).openConnection();con.setConnectTimeout(12000);con.setReadTimeout(12000);con.setInstanceFollowRedirects(false);con.setUseCaches(false);
                try{if(con.getResponseCode()!=200)throw new IOException("Lista indisponível");try(InputStream in=con.getInputStream()){return LibraryCore.parse(readBounded(in),u);}}finally{con.disconnect();}
            });
        }));dlg.show();
    }
    private static String readBounded(InputStream in) throws IOException{
        if(in==null)throw new IOException("Arquivo indisponível");ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n,total=0;
        while((n=in.read(buf))!=-1){total+=n;if(total>LibraryCore.MAX_BYTES)throw new IOException("Lista acima de 10 MB");out.write(buf,0,n);}
        return new String(out.toByteArray(),StandardCharsets.UTF_8);
    }
    private void importAsync(Callable<List<LibraryCore.Entry>> task){importAsync(task,false);}
    private void importAsync(Callable<List<LibraryCore.Entry>> task,boolean official){
        busy=true;message("Revisando lista…");worker.submit(()->{
            try{List<LibraryCore.Entry> rows=task.call();runOnUiThread(()->{busy=false;if(!isFinishing()&&!isDestroyed()&&foreground)review(rows,official);else message("Importação interrompida; revise novamente.");});}
            catch(Exception e){runOnUiThread(()->{busy=false;message("Não foi possível importar. Verifique formato, limites e conexão.");});}
        });
    }
    private void review(List<LibraryCore.Entry> rows){review(rows,false);}
    private void review(List<LibraryCore.Entry> rows,boolean official){
        if(!admin())return;final List<LibraryCore.Entry> playable=OnDemandCore.visible(rows);final int hidden=rows.size()-playable.size();LibraryCore.Plan p=LibraryCore.plan(entries,playable);
        if(p.fresh.isEmpty()){message("Nenhuma fonte nova. Duplicatas: "+p.duplicates+" • TV ao vivo, esportes e rádios ignorados: "+hidden);return;}
        if((long)entries.size()+p.fresh.size()>LibraryCore.MAX_ITEMS){message("Limite total de 10.000 fontes.");return;}
        new AlertDialog.Builder(this).setTitle("Revisar importação").setMessage(p.fresh.size()+" novas fontes • "+p.duplicates+" duplicadas • "+p.http+" HTTP • "+hidden+" fontes de TV, esportes ou rádio ignoradas.\nConfirme que você tem autorização para acessar estas fontes. Dados existentes não serão substituídos.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Confirmo e adicionar",(d,n)->{
                LibraryCore.Plan again=LibraryCore.plan(entries,playable);if(entries.size()+again.fresh.size()>LibraryCore.MAX_ITEMS||!admin())return;
                int old=entries.size();entries.addAll(again.fresh);
                if(!persist()){entries.subList(old,entries.size()).clear();return;}
                if(official)pendingOfficial=Collections.emptyList();invalidateCatalog();select("Todos");message(again.fresh.size()+" fontes adicionadas.");
            }).show();
    }
    private void choose(LibraryCore.Entry e){choose(e,e.position);}
    private void choose(LibraryCore.Entry e,long pos){
        if(switchingProfile){message("Aguarde a troca de perfil.");return;}
        if(!OnDemandCore.allowed(e)){message("Fonte fora do catálogo de vídeo.");return;}
        if(LibraryCore.cleartext(e.url))new AlertDialog.Builder(this).setTitle("Conexão HTTP sem criptografia").setMessage("Este endereço transmite dados sem proteção HTTPS. Use apenas uma fonte autorizada e de confiança. Não utilize senhas ou dados sensíveis em HTTP. Autorizar somente esta reprodução?")
            .setNegativeButton("Cancelar",null).setPositiveButton("Reproduzir HTTP",(d,n)->start(e,pos,true,false)).show();
        else start(e,pos,false,false);
    }
    private void createPlayer(boolean allowHttp,boolean qa){
        allowHttpForCurrent=allowHttp;qaMode=qa;
        DefaultHttpDataSource.Factory http=new DefaultHttpDataSource.Factory().setUserAgent("UltraCine-Android/1.00-RC8")
            .setAllowCrossProtocolRedirects(false).setConnectTimeoutMs(10000).setReadTimeoutMs(15000);
        DefaultDataSource.Factory regular=new DefaultDataSource.Factory(this,http);
        ResolvingDataSource.Factory secure=new ResolvingDataSource.Factory(regular,spec->{
            String u=spec.uri.toString();
            if(qaMode&&(u.startsWith("asset:///media/")||u.equals("asset:///radio/qa.wav")))return spec;
            if(!LibraryCore.permitted(u,allowHttpForCurrent))throw new IOException("Fonte ou segmento não autorizado");
            return spec;
        });
        activePolicy=PlaybackTuning.policy(this,false,channelPlayback());
        player=new ExoPlayer.Builder(this,new androidx.media3.exoplayer.DefaultRenderersFactory(this).setEnableDecoderFallback(true)).setSeekBackIncrementMs(10000).setSeekForwardIncrementMs(10000).setLoadControl(PlaybackTuning.load(activePolicy)).setMediaSourceFactory(new DefaultMediaSourceFactory(secure)).build();
        PlaybackTuning.apply(player,activePolicy);
        PlaybackLanguages.apply(this,profileState.active,player);
        PlayerExperience.apply(this,profileState.active,video);
        player.setPlaybackSpeed(vodEntry(current)||qaMode&&!radio()?PlayerExperience.speed(this,profileState.active):1f);
        player.setHandleAudioBecomingNoisy(true);
        player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),true);
        video.setPlayer(player);
        final ExoPlayer owner=player;
        player.addAnalyticsListener(new androidx.media3.exoplayer.analytics.AnalyticsListener(){
            @Override public void onDroppedVideoFrames(EventTime t,int count,long elapsedMs){if(player==owner)droppedFrames+=Math.max(0,count);}
            @Override public void onBandwidthEstimate(EventTime t,int elapsedMs,long bytes,long bitrate){if(player==owner&&bitrate>0)estimatedBandwidth=bitrate;}
        });
        player.addListener(new Player.Listener(){
            @Override public void onPlaybackStateChanged(int state){
                if(player!=owner)return;
                if(state==Player.STATE_BUFFERING){if(activeStarted&&!wasBuffering)rebufferCount++;wasBuffering=true;message("Carregando transmissão…");}else wasBuffering=false;
                if(state==Player.STATE_READY){recoveryIssue=RecoveryCore.Issue.NONE;updateVodControls();lastPlayerError=0;message(player.getPlayWhenReady()?"Reproduzindo":"Pausado");if(player.getDuration()>0&&startPosition>player.getDuration()-2000)player.seekTo(0);startPosition=0;}
                updateRadioToggle();updateTvSession();updateLiveActions();
                if(state==Player.STATE_ENDED&&!endedHandled){cancelRetry(true);endedHandled=true;if(!qaMode&&current!=null){current.position=0;persist();}message("Reprodução concluída.");if(!qaMode&&!pipMode&&current!=null)scheduleNextEpisode();}
            }
            @Override public void onRenderedFirstFrame(){if(player==owner){frameRendered=true;if(firstFrameMs<0)firstFrameMs=Math.max(0,SystemClock.elapsedRealtime()-playbackOpenedAt);recordViewed();}}
            @Override public void onIsPlayingChanged(boolean playing){if(player!=owner)return;if(playing){if(countdownActive){cancelNext(false);endedHandled=false;}activeStarted=true;message("Reproduzindo");getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);}else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);updateRadioToggle();updateTvSession();}
            @Override public void onPlayWhenReadyChanged(boolean playWhenReady,int reason){if(player!=owner)return;if(!playWhenReady){cancelRetry(true);recoveryWatch.reset(SystemClock.elapsedRealtime(),player.getCurrentPosition());}updateRadioToggle();updateTvSession();}
            @Override public void onPlayerError(PlaybackException error){if(player!=owner)return;lastPlayerError=error.errorCode;recoveryIssue=classifyError(error);message(recoveryIssue.label);video.showController();updateVodControls();if(recoveryIssue.retry)scheduleRetry();else cancelRetry(true);}
        });
    }
    private void start(LibraryCore.Entry e,long pos,boolean http,boolean qa){
        if(switchingProfile||!profilesReadable||profileState.restricted()&&(qa||!entries.contains(e)||!LibraryCore.permitted(e.url,false))){message("Fonte não autorizada neste perfil.");return;}
        if(!qa&&(!OnDemandCore.allowed(e)||!LibraryCore.permitted(e.url,http))){message("Fonte inválida.");return;}
        if(localPreview!=null)localPreview.stop();introHandled=false;introAutoExecuted=false;
        boolean wantLandscape=!isTv&&!qa&&OpenCatalog.landscape(e);boolean wantTvCinema=isTv&&!qa&&vodEntry(e);
        stop(false,wantLandscape&&vodLandscape);generation++;historyRecorded=false;current=e;startPosition=Math.max(0,pos);playbackOpenedAt=SystemClock.elapsedRealtime();firstFrameMs=-1;estimatedBandwidth=-1;droppedFrames=0;qaMode=qa;activeStarted=false;frameRendered=false;endedHandled=false;retry=0;recoveryCount=0;recoveryIssue=RecoveryCore.Issue.NONE;lastPlayerError=0;rebufferCount=0;wasBuffering=false;lastSaved=-1;recoveryWatch.reset(SystemClock.elapsedRealtime(),startPosition);
        setVodLandscape(wantLandscape);if(wantTvCinema){fullscreen=true;immersive();}playerBox.setVisibility(View.VISIBLE);title.setText(e.name);message("Abrindo vídeo…");configurePlaybackUi();createPlayer(http,qa);
        MediaItem.Builder item=new MediaItem.Builder().setUri(Uri.parse(e.url));
        String kind="auto".equals(e.format)?LibraryCore.format(e.url):e.format;
        if("hls".equals(kind))item.setMimeType(MimeTypes.APPLICATION_M3U8);
        if("dash".equals(kind))item.setMimeType(MimeTypes.APPLICATION_MPD);
        player.setMediaItem(item.build(),startPosition);player.prepare();player.play();requestBulkNext(e);openTvSession();arrangeWorkspace();if(liveWorkspace()&&!fullscreen)render();if(radio())radioToggle.requestFocus();else{video.showController();video.requestFocus();}
    }
    private void remember(boolean force){
        if(qaMode||player==null||current==null||!activeStarted||!entries.contains(current)||player.isCurrentMediaItemLive()||player.getPlaybackState()==Player.STATE_ENDED||endedHandled)return;
        long t=player.getCurrentPosition(),duration=player.getDuration();
        if(!LibraryCore.shouldSavePosition(t,duration,lastSaved,force))return;
        if(!vodEntry(current))return;
        long previous=current.position,previousDuration=current.lastDuration;current.position=t;current.lastDuration=duration;if(persist())lastSaved=t;else{current.position=previous;current.lastDuration=previousDuration;}
    }
    private void stop(boolean refresh){stop(refresh,false);}
    private void stop(boolean refresh,boolean keepVod){
        LibraryCore.Entry stopped=current;qaTvCinema=false;closeTvSession();restoreBrightness();getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        cancelNext(false);remember(true);if(!keepVod){if(vodLandscape)setVodLandscape(false);else if(fullscreen){fullscreen=false;immersive();}}generation++;cancelRetry(true);recoveryIssue=RecoveryCore.Issue.NONE;
        if(player!=null){ExoPlayer old=player;player=null;video.setPlayer(null);old.release();}
        current=null;bulkNextCandidate=null;bulkNextOwner=null;bulkNextRevision=-1;activePolicy=null;qaMode=false;allowHttpForCurrent=false;activeStarted=false;frameRendered=false;configurePlaybackUi();
        if(playerBox!=null)arrangeWorkspace();
        if(refresh){
            if(isTv)requestedCatalogFocus=selectedTitle!=null?"detail:watch":selectedSeries!=null?"series:watch":stopped;
            render();message("Reprodução encerrada.");
            if(!isTv)focusPrimary();else if(stopped==null&&selectedTitle==null&&selectedSeries==null)focusPrimary();
        }
    }
    private boolean online(){
        try{ConnectivityManager cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);NetworkCapabilities caps=cm.getNetworkCapabilities(cm.getActiveNetwork());return caps!=null&&caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);}
        catch(Exception ex){return false;}
    }
    private RecoveryCore.Issue classifyError(PlaybackException error){
        boolean tls=false;int status=0;
        for(Throwable t=error; t!=null; t=t.getCause()){
            if(t instanceof javax.net.ssl.SSLException||t instanceof java.security.cert.CertificateException)tls=true;
            if(t instanceof HttpDataSource.InvalidResponseCodeException)status=((HttpDataSource.InvalidResponseCodeException)t).responseCode;
            if(t.getCause()==t)break;
        }
        int code=error.errorCode;
        boolean network=code==PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED||code==PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT;
        boolean live=code==PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW;
        boolean unsupported=(code>=3000&&code<5000)||(code>=6000&&code<7000);
        return RecoveryCore.classify(tls,status,network,live,unsupported);
    }
    private void cancelRetry(boolean refund){
        if(retryScheduled&&refund)retry=Math.max(0,retry-1);
        retryToken++;retryScheduled=false;waitingNetwork=false;
    }
    private boolean mayRetry(){return player!=null&&foreground&&player.getPlayWhenReady()&&!endedHandled&&player.getPlaybackSuppressionReason()==Player.PLAYBACK_SUPPRESSION_REASON_NONE;}
    private void scheduleRetry(){
        if(!mayRetry()||retryScheduled||!recoveryIssue.retry)return;
        if(!qaMode&&!online()){waitingNetwork=true;message(RecoveryCore.Issue.OFFLINE.label);return;}
        long delay=RecoveryCore.delay(retry);
        if(delay<0){waitingNetwork=false;message("Limite de reconexão atingido. Reconecte ou escolha outra fonte.");return;}
        waitingNetwork=false;retryScheduled=true;retry++;final int g=generation,token=++retryToken;
        message(recoveryIssue.label+" Tentativa "+retry+"/"+RecoveryCore.MAX_ATTEMPTS+" em "+delay/1000+" s.");
        handler.postDelayed(()->{
            if(g!=generation||token!=retryToken)return;
            retryScheduled=false;
            if(!mayRetry()||!recoveryIssue.retry){retry=Math.max(0,retry-1);return;}
            if(!qaMode&&!online()){retry=Math.max(0,retry-1);waitingNetwork=true;message(RecoveryCore.Issue.OFFLINE.label);return;}
            if(player.getPlaybackState()==Player.STATE_READY&&player.isPlaying()&&recoveryIssue==RecoveryCore.Issue.NONE){retry=Math.max(0,retry-1);return;}
            restartCurrent();
        },delay);
    }
    private void restartCurrent(){
        if(player==null||current==null)return;
        boolean live=player.isCurrentMediaItemLive()||(!qaMode&&!vodEntry(current));
        long pos=RecoveryCore.resume(player.getCurrentPosition(),player.getDuration(),live,player.getPlaybackState()==Player.STATE_ENDED);
        recoveryCount++;endedHandled=false;frameRendered=false;lastPlayerError=0;
        recoveryWatch.reset(SystemClock.elapsedRealtime(),pos);
        player.stop();if(live)player.seekToDefaultPosition();else player.seekTo(pos);
        player.prepare();player.play();
    }
    private void manualReconnect(){if(player!=null){generation++;cancelRetry(false);retry=0;recoveryIssue=RecoveryCore.Issue.NONE;restartCurrent();}}
    private final Runnable heartbeat=new Runnable(){@Override public void run(){
        // No live-list polling in the on-demand edition.
        if(foreground&&SystemClock.elapsedRealtime()-lastGuideTick>=30000){lastGuideTick=SystemClock.elapsedRealtime();refreshGuideLabels();}
        if(player!=null&&foreground){
            maybeAutoIntro();refreshIntro();remember(false);long now=SystemClock.elapsedRealtime(),pos=player.getCurrentPosition();
            int state=player.getPlaybackState();
            boolean eligible=state==Player.STATE_READY||state==Player.STATE_BUFFERING;
            boolean stalled=recoveryWatch.observe(now,pos,mayRetry(),eligible,player.isPlaying());
            if(recoveryWatch.recovered(now)){retry=0;recoveryIssue=RecoveryCore.Issue.NONE;cancelRetry(false);}
            if(waitingNetwork&&online()&&mayRetry())scheduleRetry();
            if(stalled&&!retryScheduled&&mayRetry()&&(recoveryIssue==RecoveryCore.Issue.NONE||recoveryIssue.retry)){
                recoveryIssue=RecoveryCore.Issue.NETWORK;scheduleRetry();
            }
        }
        handler.postDelayed(this,2000);
    }};
    private void nextEpisode(){
        if(current==null||qaMode)return;
        cancelNext(false);LibraryCore.Entry next=nextCandidate();
        if(next==null){message("Próximo episódio não identificado com segurança.");return;}
        if(!foreground||pipMode)return;playNextCandidate(next);
    }
    private void trackDialog(int type,String heading){
        if(player==null)return;
        List<String> names=new ArrayList<>();List<TrackSelectionOverride> choices=new ArrayList<>();
        names.add(type==C.TRACK_TYPE_TEXT?"Usar preferência do perfil":type==C.TRACK_TYPE_VIDEO?"Automático (preferência do aparelho)":"Usar preferência do perfil");choices.add(null);
        if(type==C.TRACK_TYPE_TEXT){names.add("Desativar legendas");choices.add(null);}
        for(Tracks.Group group:player.getCurrentTracks().getGroups())if(group.getType()==type)
            for(int i=0;i<group.length;i++)if(group.isTrackSupported(i)){
                Format f=group.getTrackFormat(i);String label=type==C.TRACK_TYPE_VIDEO?(f.height>0?f.height+"p":"Vídeo")+(f.bitrate>0?" • "+f.bitrate/1000+" kbps":""):(f.label!=null?f.label:f.language!=null?f.language:"Faixa "+(i+1));
                names.add(label+(group.isTrackSelected(i)?" • ativa":""));choices.add(new TrackSelectionOverride(group.getMediaTrackGroup(),i));
            }
        final int g=generation;new AlertDialog.Builder(this).setTitle(heading).setItems(names.toArray(new String[0]),(d,index)->{
            if(player==null||g!=generation)return;
            TrackSelectionParameters.Builder p=player.getTrackSelectionParameters().buildUpon().clearOverridesOfType(type).setTrackTypeDisabled(type,type==C.TRACK_TYPE_TEXT&&(index==1||index==0&&LanguagePreferenceCore.disabled(PlaybackLanguages.get(this,profileState.active,true))));
            if(choices.get(index)!=null)p.addOverride(choices.get(index));
            player.setTrackSelectionParameters(p.build());message(heading+": "+names.get(index));
        }).setNegativeButton("Fechar",null).show();
    }
    private void qaDialog(){new AlertDialog.Builder(this).setTitle("Teste com mídia sintética").setItems(new String[]{"MP4 local","HLS duas qualidades","DASH local"},(d,n)->startQa(n)).setNegativeButton("Fechar",null).show();}
    void startQaRadio(){start(new LibraryCore.Entry("Rádio QA","asset:///radio/qa.wav","","Rádios","file",""),0,false,true);}
    boolean qaAudioPlaying(){return player!=null&&radio()&&player.isPlaying()&&player.getCurrentPosition()>250&&player.getCurrentTracks().isTypeSelected(C.TRACK_TYPE_AUDIO);}
    void startQa(int n){
        String[] path={"qa.mp4","hls/master.m3u8","dash/manifest.mpd"},format={"file","hls","dash"};
        if(n<0||n>=path.length)return;start(new LibraryCore.Entry("UltraCine QA "+format[n],"asset:///media/"+path[n],"","Filmes",format[n],""),0,false,true);
    }
    void startQaLandscape(){startQa(0);if(!isTv){setVodLandscape(true);arrangeWorkspace();}else{qaTvCinema=true;fullscreen=true;immersive();arrangeWorkspace();video.requestFocus();}}
    boolean qaLandscapeMode(){return vodLandscape&&fullscreen;}
    boolean qaVideoFits(){return video!=null&&video.getWidth()>0&&video.getHeight()>0&&video.getWidth()<=outer.getWidth()&&video.getHeight()<=outer.getHeight();}
    void qaSetLanguages(String audio,String subtitles){PlaybackLanguages.save(this,profileState.active,false,audio);PlaybackLanguages.save(this,profileState.active,true,subtitles);}
    boolean qaLanguageSelected(String audio,String subtitles,boolean disabled){
        if(player==null)return false;TrackSelectionParameters p=player.getTrackSelectionParameters();
        return p.preferredAudioLanguages.contains(audio)&&(subtitles==null||p.preferredTextLanguages.contains(subtitles))&&p.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)==disabled;
    }
    void qaSetPlaybackMode(String mode){PlaybackTuning.save(this,PlaybackPolicy.Mode.parse(mode));}
    int qaVideoLimit(){return player==null?-1:player.getTrackSelectionParameters().maxVideoHeight;}
    int qaBitrateLimit(){return player==null?-1:player.getTrackSelectionParameters().maxVideoBitrate;}
    void qaShowDiagnostics(){playbackDiagnostics();}
    void qaRepeat(){if(qaMode&&player!=null)player.setRepeatMode(Player.REPEAT_MODE_ONE);}
    long qaPosition(){return player==null?-1:player.getCurrentPosition();}
    boolean qaIntroAutoExecuted(){return introAutoExecuted;}
    boolean qaHasFrame(){return frameRendered&&player!=null&&player.getCurrentPosition()>250;}
    int qaRecoveryCount(){return recoveryCount;}
    boolean qaHasError(){return player!=null&&player.getPlayerError()!=null;}
    @Override protected void onStart(){super.onStart();foreground=true;metadataForeground=true;openTvSession();refreshGuideLabels();}
    @Override protected void onStop(){foreground=false;metadataForeground=false;if(localPreview!=null)localPreview.stop();closeTvSession();cancelNext(false);restoreBrightness();getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);if(player!=null){remember(true);player.pause();}super.onStop();}
    // Some TV remotes deliver media keys through the system MediaSession rather than Activity.
    private void openTvSession(){
        if(!foreground||player==null||tvSession!=null)return;
        tvSession=new android.media.session.MediaSession(this,"UltraCine");
        final android.media.session.MediaSession owner=tvSession;
        tvSession.setFlags(android.media.session.MediaSession.FLAG_HANDLES_MEDIA_BUTTONS|android.media.session.MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        tvSession.setCallback(new android.media.session.MediaSession.Callback(){
            @Override public boolean onMediaButtonEvent(Intent intent){
                if(tvSession!=owner)return false;
                KeyEvent event=intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                if(event!=null&&handleTvMediaKey(event))return true;
                return super.onMediaButtonEvent(intent);
            }
            @Override public void onPlay(){if(tvSession==owner)tvMediaAction(KeyEvent.KEYCODE_MEDIA_PLAY);}
            @Override public void onPause(){if(tvSession==owner)tvMediaAction(KeyEvent.KEYCODE_MEDIA_PAUSE);}
            @Override public void onStop(){if(tvSession==owner)tvMediaAction(KeyEvent.KEYCODE_MEDIA_STOP);}
            @Override public void onFastForward(){if(tvSession==owner)tvMediaAction(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD);}
            @Override public void onRewind(){if(tvSession==owner)tvMediaAction(KeyEvent.KEYCODE_MEDIA_REWIND);}
            @Override public void onSkipToNext(){if(tvSession==owner)tvMediaAction(KeyEvent.KEYCODE_MEDIA_NEXT);}
        },handler);
        updateTvSession();tvSession.setActive(true);
    }
    private void closeTvSession(){
        if(tvSession!=null){tvSession.setActive(false);tvSession.release();tvSession=null;}
    }
    private void updateTvSession(){
        if(tvSession==null||player==null)return;
        long actions=android.media.session.PlaybackState.ACTION_PLAY|android.media.session.PlaybackState.ACTION_PAUSE|android.media.session.PlaybackState.ACTION_PLAY_PAUSE|android.media.session.PlaybackState.ACTION_STOP;
        if((qaMode||vodEntry(current))&&!player.isCurrentMediaItemLive()&&player.isCurrentMediaItemSeekable())actions|=android.media.session.PlaybackState.ACTION_FAST_FORWARD|android.media.session.PlaybackState.ACTION_REWIND;
        if(!qaMode&&nextCandidate()!=null)actions|=android.media.session.PlaybackState.ACTION_SKIP_TO_NEXT;
        int state=player.getPlaybackState()==Player.STATE_ENDED?android.media.session.PlaybackState.STATE_STOPPED:player.getPlaybackState()==Player.STATE_BUFFERING&&player.getPlayWhenReady()?android.media.session.PlaybackState.STATE_BUFFERING:player.isPlaying()?android.media.session.PlaybackState.STATE_PLAYING:android.media.session.PlaybackState.STATE_PAUSED;
        tvSession.setPlaybackState(new android.media.session.PlaybackState.Builder().setActions(actions).setState(state,Math.max(0,player.getCurrentPosition()),player.isPlaying()?player.getPlaybackParameters().speed:0f).build());
    }
    private void tvMediaAction(int code){
        if(!foreground||player==null)return;
        if(code==KeyEvent.KEYCODE_MEDIA_STOP)stop(true);
        else if(code==KeyEvent.KEYCODE_MEDIA_NEXT){if(!qaMode&&nextCandidate()!=null)nextEpisode();}
        else if(code==KeyEvent.KEYCODE_MEDIA_REWIND||code==KeyEvent.KEYCODE_MEDIA_FAST_FORWARD){
            if((qaMode||vodEntry(current))&&!player.isCurrentMediaItemLive()&&player.isCurrentMediaItemSeekable()){
                if(code==KeyEvent.KEYCODE_MEDIA_REWIND)player.seekBack();else player.seekForward();
            }
        }else if(code==KeyEvent.KEYCODE_MEDIA_PAUSE||code==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE&&player.getPlayWhenReady()&&player.getPlaybackState()!=Player.STATE_ENDED){cancelNext(false);player.pause();}
        else if(code==KeyEvent.KEYCODE_MEDIA_PLAY||code==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE){cancelNext(false);if(player.getPlaybackState()==Player.STATE_ENDED)player.seekToDefaultPosition();player.play();}
        if(player!=null&&!radio())video.showController();
        updateTvSession();
    }
    private boolean handleTvMediaKey(KeyEvent event){
        if(!foreground||player==null)return false;
        int code=event.getKeyCode();
        if(isTv&&channelPlayback()&&(code==KeyEvent.KEYCODE_CHANNEL_UP||code==KeyEvent.KEYCODE_CHANNEL_DOWN)){if(event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0)channelStep(code==KeyEvent.KEYCODE_CHANNEL_UP?1:-1);return true;}
        boolean media=code==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE||code==KeyEvent.KEYCODE_MEDIA_PLAY||code==KeyEvent.KEYCODE_MEDIA_PAUSE||code==KeyEvent.KEYCODE_MEDIA_STOP||code==KeyEvent.KEYCODE_MEDIA_REWIND||code==KeyEvent.KEYCODE_MEDIA_FAST_FORWARD||code==KeyEvent.KEYCODE_MEDIA_NEXT;
        if(media&&event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0)tvMediaAction(code);
        return media;
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event){return handleTvMediaKey(event)||super.dispatchKeyEvent(event);}
    boolean qaPlayWhenReady(){return player!=null&&player.getPlayWhenReady();}
    boolean qaPlayerPresent(){return player!=null;}
    boolean qaChromeOverVideo(){return videoStage!=null&&playerChrome!=null&&playerChrome.getParent()==videoStage&&video.getParent()==videoStage;}
    String[] qaPrimaryLabels(){String[] labels=new String[primaryTabs.size()];for(int i=0;i<labels.length;i++)labels[i]=primaryTabs.get(i).getText().toString();return labels;}
    boolean qaPrimaryTabsVisible(){
        if(primaryTabs.size()!=navLabels.length)return false;
        for(Button tab:primaryTabs){android.graphics.Rect visible=new android.graphics.Rect();if(!tab.isShown()||tab.getWidth()<=0||tab.getHeight()<=0||!tab.getGlobalVisibleRect(visible)||visible.width()<tab.getWidth()-1||visible.height()<tab.getHeight()-1)return false;}
        return true;
    }
    boolean qaImportedFirst(){
        int imported=-1,other=-1;
        for(int i=0;i<catalog.getChildCount();i++){View v=catalog.getChildAt(i);
            if(v instanceof LinearLayout){LinearLayout row=(LinearLayout)v;if(row.getChildCount()>0&&row.getChildAt(0) instanceof TextView&&"Explore o catálogo".contentEquals(((TextView)row.getChildAt(0)).getText()))imported=i;}
            if(v instanceof TextView&&"Outras sugestões da biblioteca".contentEquals(((TextView)v).getText()))other=i;
        }return imported>=0&&(other<0||imported<other);
    }
    long qaFirstFrameMs(){return firstFrameMs;}
    int qaStartupBuffer(){return activePolicy==null?0:activePolicy.startMs;}
    float qaPlaybackSpeed(){return player==null?0:player.getPlaybackParameters().speed;}
    int qaResizeMode(){return video.getResizeMode();}
    boolean qaAutoNext(){return PlayerExperience.autoNext(this,profileState.active);}

    boolean qaPlaybackAreaVisible(){return playerBox!=null&&playerBox.isShown();}
    boolean qaCatalogOnly(){return player==null&&!qaPlaybackAreaVisible()&&playerBox.getVisibility()==View.GONE&&libraryPane.isShown()&&workspace.getOrientation()==LinearLayout.VERTICAL&&libraryPane.getLayoutParams().width==ViewGroup.LayoutParams.MATCH_PARENT;}
    boolean qaFullCatalogWidth(){return qaCatalogOnly()&&workspace.getWidth()>0&&libraryPane.getWidth()==workspace.getWidth();}
    boolean qaCinemaMode(){return fullscreen&&player!=null;}

    @Override public void onBackPressed(){if(vodLandscape||qaTvCinema||isTv&&fullscreen&&!qaMode&&vodEntry(current)){stop(true);return;}if(fullscreen){toggleFullscreen();return;}if(player!=null){stop(true);return;}if(selectedTitle!=null||selectedSeries!=null){backCatalog();return;}if(!OnDemandCore.HOME.equals(filter)){select(OnDemandCore.HOME);focusPrimary();return;}super.onBackPressed();}
    @Override protected void onDestroy(){if(offeredCatalogImport!=null)offeredCatalogImport.dismiss();if(localPreview!=null)localPreview.stop();clearBackupPass();clearSync();handler.removeCallbacksAndMessages(null);stop(false);worker.shutdownNow();bulkWorker.shutdownNow();artworkWorker.shutdownNow();metadataWorker.shutdownNow();artworkThumbs.evictAll();artworkPending=null;super.onDestroy();}
}
