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
    private static final int BG=0xff080e18, CARD=0xff172638, TEXT=0xfff1f7fb, MUTED=0xffa4b8ca, ACCENT=0xff66e0d1;
    private static final int PICK=71,BACKUP_EXPORT=72,BACKUP_IMPORT=73,GUIDE_PICK=74;
    private char[] pendingBackupPass;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ArrayList<LibraryCore.Entry> entries=new ArrayList<>();
    private SecureLibrary store;
    private GuideCore.Guide guide=GuideCore.empty();
    private final Map<TextView,LibraryCore.Entry> guideLabels=new LinkedHashMap<>();
    private TextView liveGuideInfo;
    private Button groupButton,sortButton;
    private String liveGroup=null, lastGuideUrl=null;
    private boolean liveFavoritesFirst=true;
    private long lastGuideTick=0;
    private boolean writable=true, busy=false, isTv=false, activeStarted=false, frameRendered=false, endedHandled=false;
    private volatile boolean allowHttpForCurrent=false, qaMode=false;
    private int retry=0, generation=0, visibleLimit=80;
    private long startPosition=0, lastSaved=-1, lastProgress=0, stallSince=0, healthySince=0;
    private boolean retryScheduled=false, waitingNetwork=false, foreground=false, fullscreen=false;
    private String filter="Início";
    private LibraryCore.Entry current=null;
    private ExoPlayer player;
    private PlayerView video;
    private LinearLayout outer, root, catalog, playerBox, filters, primaryNav;
    private boolean pipMode=false;
    private View filterScroll;
    private ScrollView libraryScroll;
    private TextView title,status,total;
    private EditText search;
    private final String[] categories={"Todos","Esportes","Infantil","Rádios","A revisar","Continuar"};
    private final String[] navLabels={"Início","TV ao vivo","Filmes","Séries","Minha lista"};
    private final String[] navTargets={"Início","TV ao vivo","Filmes","Séries","Favoritos"};

    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        isTv=(getResources().getConfiguration().uiMode&Configuration.UI_MODE_TYPE_MASK)==Configuration.UI_MODE_TYPE_TELEVISION;
        store=new SecureLibrary(this);
        try{entries.addAll(store.read());}catch(Exception ex){writable=false;}
        buildUi();
        if(!writable)message("Biblioteca cifrada indisponível. Alterações bloqueadas para preservar seus dados.");
        worker.submit(()->{
            try{GuideCore.Guide cached=store.readGuide();runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                guide=cached;if(filter.equals("TV ao vivo")&&!fullscreen)refreshGuideLabels();
            });}catch(Exception ex){runOnUiThread(()->{if(!isDestroyed())message("Não foi possível abrir o guia local. Importe outro arquivo; sua biblioteca foi preservada.");});}
        });
        handler.postDelayed(heartbeat,2000);
    }

    private float dp(float n){return n*getResources().getDisplayMetrics().density;}
    private int px(float n){return Math.round(dp(n));}
    private GradientDrawable shape(int color,int stroke,int width){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(11));if(width>0)d.setStroke(px(width),stroke);return d;}
    private TextView text(String value,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(value);t.setTextColor(color);t.setTextSize(isTv?size+2:size);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;
    }
    private Button button(String label,Runnable action){
        Button b=new Button(this);b.setText(label);b.setTextColor(TEXT);b.setAllCaps(false);b.setTextSize(isTv?17:14);b.setMinHeight(px(isTv?54:46));
        b.setPadding(px(12),px(6),px(12),px(6));b.setFocusable(true);
        StateListDrawable states=new StateListDrawable();states.addState(new int[]{android.R.attr.state_focused},shape(CARD,ACCENT,3));
        states.addState(new int[]{android.R.attr.state_pressed},shape(0xff284350,ACCENT,2));states.addState(new int[]{android.R.attr.state_selected},shape(0xff183b40,ACCENT,1));states.addState(new int[]{},shape(CARD,0xff334356,1));b.setBackground(states);
        b.setOnClickListener(v->action.run());return b;
    }
    private void add(LinearLayout parent,View v){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);p.setMargins(px(3),px(3),px(3),px(3));parent.addView(v,p);}
    private LinearLayout horizontal(){LinearLayout v=new LinearLayout(this);v.setGravity(Gravity.CENTER_VERTICAL);v.setOrientation(LinearLayout.HORIZONTAL);return v;}
    private LinearLayout scrollingRow(LinearLayout parent){
        HorizontalScrollView s=new HorizontalScrollView(this);s.setHorizontalScrollBarEnabled(false);s.setFillViewport(false);LinearLayout row=horizontal();s.addView(row);parent.addView(s,new LinearLayout.LayoutParams(-1,-2));return row;
    }
    private void buildUi(){
        outer=new LinearLayout(this);outer.setOrientation(isTv?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);outer.setBackgroundColor(BG);
        outer.setPadding(px(10),px(8),px(10),px(8));setContentView(outer);
        outer.setOnApplyWindowInsetsListener((v,insets)->{
            if(pipMode)v.setPadding(0,0,0,0);else v.setPadding(px(10)+insets.getSystemWindowInsetLeft(),px(8)+insets.getSystemWindowInsetTop(),px(10)+insets.getSystemWindowInsetRight(),px(8)+insets.getSystemWindowInsetBottom());return insets;
        });
        primaryNav=new LinearLayout(this);primaryNav.setOrientation(isTv?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        primaryNav.setGravity(isTv?Gravity.TOP:Gravity.CENTER_VERTICAL);primaryNav.setPadding(px(3),px(6),px(3),px(3));
        if(isTv)outer.addView(primaryNav,new LinearLayout.LayoutParams(px(170),-1));
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(BG);
        outer.addView(root,isTv?new LinearLayout.LayoutParams(0,-1,1):new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout brand=horizontal();TextView logo=text("UltraTV",27,ACCENT,true);brand.addView(logo,new LinearLayout.LayoutParams(0,-2,1));
        add(brand,button("Buscar",()->{select("Todos");search.requestFocus();if(!isTv)((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(search,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);}));
        add(brand,button("Configurações",this::settingsDialog));root.addView(brand);
        playerBox=new LinearLayout(this);playerBox.setOrientation(LinearLayout.VERTICAL);playerBox.setVisibility(View.GONE);root.addView(playerBox,new LinearLayout.LayoutParams(-1,-2));
        title=text("Reprodução",20,TEXT,true);playerBox.addView(title);
        video=new PlayerView(this);video.setUseController(true);video.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING);video.setBackgroundColor(Color.BLACK);
        video.setFocusable(true);playerBox.addView(video,new LinearLayout.LayoutParams(-1,px(isTv?235:185)));
        LinearLayout controls=scrollingRow(playerBox);
        add(controls,button("Tela cheia",this::toggleFullscreen));
        if(pipSupported())add(controls,button("Janela flutuante",this::enterPip));
        add(controls,button("Reconectar",this::manualReconnect));
        add(controls,button("Qualidade",()->trackDialog(C.TRACK_TYPE_VIDEO,"Qualidade")));
        add(controls,button("Áudio",()->trackDialog(C.TRACK_TYPE_AUDIO,"Áudio")));
        add(controls,button("Legendas",()->trackDialog(C.TRACK_TYPE_TEXT,"Legendas")));
        add(controls,button("Próximo episódio",this::nextEpisode));
        add(controls,button("Parar",()->stop(true)));
        status=text("",13,MUTED,false);root.addView(status);
        search=new EditText(this);search.setSingleLine(true);search.setTextColor(TEXT);search.setHintTextColor(MUTED);search.setHint("Buscar na biblioteca");search.setTextSize(isTv?19:15);search.setBackground(shape(CARD,0xff334356,1));search.setPadding(px(10),px(9),px(10),px(9));root.addView(search,new LinearLayout.LayoutParams(-1,-2));
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){visibleLimit=80;handler.removeCallbacks(refreshCatalog);handler.postDelayed(refreshCatalog,150);}public void afterTextChanged(Editable e){}});
        filters=scrollingRow(root);filterScroll=(View)filters.getParent();
        for(String c:categories)add(filters,button(c,()->select(c)));
        total=text("",14,MUTED,false);root.addView(total);
        libraryScroll=new ScrollView(this);catalog=new LinearLayout(this);catalog.setOrientation(LinearLayout.VERTICAL);libraryScroll.addView(catalog);root.addView(libraryScroll,new LinearLayout.LayoutParams(-1,0,1));
        for(int i=0;i<navLabels.length;i++){final String target=navTargets[i];Button b=button(navLabels[i],()->select(target));b.setTag(target);b.setId(View.generateViewId());
            if(isTv)primaryNav.addView(b,new LinearLayout.LayoutParams(-1,px(60)));
            else{b.setPadding(px(2),px(4),px(2),px(4));b.setTextSize(12);b.setMinimumWidth(0);b.setMinWidth(0);b.setSingleLine(false);primaryNav.addView(b,new LinearLayout.LayoutParams(0,px(58),1));}}
        if(!isTv)outer.addView(primaryNav,new LinearLayout.LayoutParams(-1,-2));
        if(isTv){for(int i=0;i<primaryNav.getChildCount();i++){
            View item=primaryNav.getChildAt(i);
            item.setNextFocusUpId(primaryNav.getChildAt(Math.max(0,i-1)).getId());
            item.setNextFocusDownId(primaryNav.getChildAt(Math.min(primaryNav.getChildCount()-1,i+1)).getId());
        }}
        render();if(isTv)focusPrimary();resizePlayer();
    }
    private void resizePlayer(){
        if(video==null||fullscreen||pipMode)return;
        int h=getResources().getConfiguration().screenHeightDp;
        video.getLayoutParams().height=px(Math.max(120,Math.min(isTv?280:240,h/3)));video.requestLayout();
    }
    private void toggleFullscreen(){
        if(player==null||pipMode)return;
        fullscreen=!fullscreen;primaryNav.setVisibility(fullscreen?View.GONE:View.VISIBLE);
        for(int i=0;i<root.getChildCount();i++){View v=root.getChildAt(i);if(v!=playerBox)v.setVisibility(fullscreen?View.GONE:View.VISIBLE);}
        if(fullscreen){
            playerBox.setLayoutParams(new LinearLayout.LayoutParams(-1,0,1));video.setLayoutParams(new LinearLayout.LayoutParams(-1,0,1));
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }else{
            playerBox.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));video.setLayoutParams(new LinearLayout.LayoutParams(-1,px(185)));
            getWindow().getDecorView().setSystemUiVisibility(0);resizePlayer();render();
        }
        video.requestFocus();
    }
    private boolean pipSupported(){
        return !isTv&&Build.VERSION.SDK_INT>=26&&getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE);
    }
    private void enterPip(){
        if(!pipSupported()||player==null||pipMode||player.getPlaybackState()==Player.STATE_ENDED)return;
        if(player.getVideoSize().width<=0||player.getVideoSize().height<=0){message("Aguarde o vídeo ficar disponível.");return;}
        try{
            android.graphics.Rect source=new android.graphics.Rect();video.getGlobalVisibleRect(source);
            PictureInPictureParams.Builder params=new PictureInPictureParams.Builder().setAspectRatio(new android.util.Rational(16,9));
            if(!source.isEmpty())params.setSourceRectHint(source);
            if(!enterPictureInPictureMode(params.build()))message("O aparelho não liberou a janela flutuante.");
        }catch(IllegalStateException|IllegalArgumentException|SecurityException ex){message("Janela flutuante indisponível neste aparelho.");}
    }
    @Override public void onPictureInPictureModeChanged(boolean inPip,Configuration c){
        super.onPictureInPictureModeChanged(inPip,c);
        if(root==null||video==null)return;pipMode=inPip;
        if(inPip){
            outer.setPadding(0,0,0,0);primaryNav.setVisibility(View.GONE);
            for(int i=0;i<root.getChildCount();i++){View child=root.getChildAt(i);if(child!=playerBox)child.setVisibility(View.GONE);}
            for(int i=0;i<playerBox.getChildCount();i++){View child=playerBox.getChildAt(i);if(child!=video)child.setVisibility(View.GONE);}
            playerBox.setLayoutParams(new LinearLayout.LayoutParams(-1,0,1));video.setLayoutParams(new LinearLayout.LayoutParams(-1,0,1));
            video.hideController();video.setUseController(false);
        }else{
            for(int i=0;i<playerBox.getChildCount();i++)playerBox.getChildAt(i).setVisibility(View.VISIBLE);
            for(int i=0;i<root.getChildCount();i++){View child=root.getChildAt(i);if(child!=playerBox)child.setVisibility(fullscreen?View.GONE:View.VISIBLE);}
            primaryNav.setVisibility(fullscreen?View.GONE:View.VISIBLE);
            if(!fullscreen){playerBox.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));video.setLayoutParams(new LinearLayout.LayoutParams(-1,px(185)));resizePlayer();render();}
            outer.setPadding(px(10),px(8),px(10),px(8));outer.requestApplyInsets();video.setUseController(true);
            if(player==null)playerBox.setVisibility(View.GONE);
        }
    }
    @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);resizePlayer();}
    private String guideTime(long time){
        return new java.text.SimpleDateFormat("dd/MM HH:mm",new Locale("pt","BR")).format(new Date(time));
    }
    private String guideSummary(LibraryCore.Entry e,long now){
        if(guide.programmeCount==0)return "Guia não importado";
        if(guide.match(e)==null)return "Canal sem associação no guia";
        GuideCore.Programme active=guide.now(e,now),next=guide.next(e,now);
        String a=active==null?"Sem programação atual":"Agora: "+active.title+" • até "+guideTime(active.end);
        return next==null?a:a+"\nA seguir: "+guideTime(next.start)+" • "+next.title;
    }
    private void refreshGuideLabels(){
        long time=System.currentTimeMillis();
        for(Map.Entry<TextView,LibraryCore.Entry> e:guideLabels.entrySet())e.getKey().setText(guideSummary(e.getValue(),time));
        if(liveGuideInfo!=null)liveGuideInfo.setText(guide.programmeCount>0?"Guia importado em "+guideTime(guide.importedAt)+" • horários do aparelho":"Importe um guia XMLTV para visualizar os horários.");
    }
    private void renderLiveControls(){
        LinearLayout row=scrollingRow(catalog);
        add(row,button("Guia EPG",this::guideDialog));
        groupButton=button(liveGroup==null?"Todos os grupos":"Grupo: "+(liveGroup.isEmpty()?"Sem grupo":LibraryCore.truncate(liveGroup,28)),this::groupDialog);add(row,groupButton);
        sortButton=button(liveFavoritesFirst?"Favoritos primeiro":"Ordem A–Z",()->{liveFavoritesFirst=!liveFavoritesFirst;render();if(isTv&&sortButton!=null)sortButton.requestFocus();});add(row,sortButton);
        liveGuideInfo=text("",12,MUTED,false);catalog.addView(liveGuideInfo);refreshGuideLabels();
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
        new AlertDialog.Builder(this).setTitle("Programação • "+e.name).setMessage(note.toString()).setPositiveButton("Assistir",(d,n)->choose(e)).setNeutralButton("Importar guia",(d,n)->guideDialog()).setNegativeButton("Fechar",null).show();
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
                try{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");startActivityForResult(i,GUIDE_PICK);}
                catch(ActivityNotFoundException ex){message("Seletor indisponível; consulte um guia HTTPS.");}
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
                if(filter.equals("TV ao vivo")&&!fullscreen&&!pipMode)render();else refreshGuideLabels();
                message("Guia atualizado: "+guide.programmeCount+" programas. Não foram adicionadas fontes de vídeo.");
            });}catch(Exception ex){runOnUiThread(()->{busy=false;if(!isDestroyed())message("Guia não importado: confira arquivo, horários, limite de 8 MB e conexão. O guia anterior foi preservado.");});}
        });
    }
    private void settingsDialog(){
        String[] actions={"Adicionar fonte","Importar M3U","Lista HTTPS","Continuar assistindo","Exportar backup cifrado","Restaurar backup cifrado","Guia eletrônico de programação","Testes do aparelho"};
        new AlertDialog.Builder(this).setTitle("Configurações").setItems(actions,(d,n)->{
            switch(n){case 0:addDialog();break;case 1:openFile();break;case 2:remoteDialog();break;case 3:select("Continuar");break;case 4:backupDialog(true);break;case 5:backupDialog(false);break;case 6:guideDialog();break;case 7:qaDialog();break;}
        }).setNegativeButton("Fechar",null).show();
    }
    private void select(String target){
        filter=target;visibleLimit=80;search.setText("");handler.removeCallbacks(refreshCatalog);search.clearFocus();render();libraryScroll.scrollTo(0,0);
    }
    private void focusPrimary(){
        if(primaryNav==null||primaryNav.getVisibility()!=View.VISIBLE)return;
        for(int i=0;i<primaryNav.getChildCount();i++){
            View v=primaryNav.getChildAt(i);if(filter.equals(v.getTag())){v.requestFocus();return;}
        }
        if(primaryNav.getChildCount()>0)primaryNav.getChildAt(0).requestFocus();
    }
    private final Runnable refreshCatalog=()->render();
    private void renderHome(){
        LinearLayout hero=new LinearLayout(this);hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(px(22),px(20),px(22),px(20));GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff214454,0xff101b29});bg.setCornerRadius(dp(18));hero.setBackground(bg);catalog.addView(hero,new LinearLayout.LayoutParams(-1,-2));
        LibraryCore.Entry featured=LibraryCore.featured(entries);
        if(featured==null){
            hero.addView(text("Seu universo de entretenimento",26,TEXT,true));hero.addView(text("Reúna suas fontes autorizadas em uma biblioteca.",15,MUTED,false));
            add(hero,button("Adicionar fontes",this::settingsDialog));add(hero,button("Explorar biblioteca",()->select("Todos")));
        }else{
            hero.addView(text(featured.category,14,ACCENT,true));hero.addView(text(featured.name,26,TEXT,true));
            add(hero,button(featured.position>0?"Continuar assistindo":"Assistir",()->choose(featured)));
        }
        for(String group:new String[]{"Continuar","Filmes","Séries","TV ao vivo","Favoritos"}){
            List<LibraryCore.Entry> rows=LibraryCore.search(entries,group,"");if(rows.isEmpty())continue;
            TextView heading=text(group.equals("Continuar")?"Continuar assistindo":group.equals("Favoritos")?"Minha lista":group,20,TEXT,true);heading.setPadding(0,px(16),0,px(7));catalog.addView(heading);
            LinearLayout shelf=scrollingRow(catalog);
            for(LibraryCore.Entry entry:rows.subList(0,Math.min(rows.size(),12))){
                Button card=button((entry.position>0?"▶ Continuar: ":"▶ ")+entry.name,()->choose(entry));card.setMaxLines(3);card.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(px(isTv?220:160),px(isTv?120:104));lp.setMargins(px(2),px(3),px(8),px(3));shelf.addView(card,lp);
            }
            add(catalog,button("Ver todos • "+heading.getText(),()->select(group)));
        }
    }
    private void render(){
        if(catalog==null)return;
        boolean home=filter.equals("Início");
        if(!fullscreen&&!pipMode){search.setVisibility(home?View.GONE:View.VISIBLE);filterScroll.setVisibility(home?View.GONE:View.VISIBLE);total.setVisibility(home?View.GONE:View.VISIBLE);}
        for(int i=0;i<primaryNav.getChildCount();i++){View v=primaryNav.getChildAt(i);if(v instanceof Button){boolean active=filter.equals(v.getTag());bStyle((Button)v,active);v.setSelected(active);}}
        guideLabels.clear();liveGuideInfo=null;groupButton=null;sortButton=null;catalog.removeAllViews();if(home){renderHome();return;}
        List<LibraryCore.Entry> rows=LibraryCore.search(entries,filter,search.getText().toString());
        if(filter.equals("TV ao vivo")){renderLiveControls();rows=LibraryCore.organizeChannels(rows,liveGroup,liveFavoritesFirst);}
        total.setText((filter.equals("Favoritos")?"Minha lista":filter)+" • "+rows.size()+" fontes");
        for(int i=0;i<filters.getChildCount();i++){View v=filters.getChildAt(i);if(v instanceof Button)bStyle((Button)v,((Button)v).getText().toString().equals(filter));}
        if(rows.isEmpty()){TextView empty=text("Nenhum título nesta categoria.",16,MUTED,false);catalog.addView(empty);return;}
        int until=Math.min(rows.size(),visibleLimit);
        for(int i=0;i<until;i++){
            LibraryCore.Entry e=rows.get(i);LinearLayout row=horizontal();row.setPadding(px(3),px(3),px(3),px(3));
            LinearLayout.LayoutParams line=new LinearLayout.LayoutParams(-1,-2);line.bottomMargin=px(5);row.setBackground(shape(0xff111c29,0,0));
            Button play=button((e.position>0?"▶ Continuar: ":"▶ ")+e.name+(LibraryCore.cleartext(e.url)?" • HTTP":""),()->choose(e));
            play.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);play.setSingleLine(true);play.setEllipsize(android.text.TextUtils.TruncateAt.END);
            if(LibraryCore.live(e)){
                LinearLayout info=new LinearLayout(this);info.setOrientation(LinearLayout.VERTICAL);info.addView(play,new LinearLayout.LayoutParams(-1,-2));
                TextView schedule=text(guideSummary(e,System.currentTimeMillis()),12,MUTED,false);schedule.setPadding(px(8),px(4),px(8),px(3));schedule.setMaxLines(3);schedule.setEllipsize(TextUtils.TruncateAt.END);info.addView(schedule);
                guideLabels.put(schedule,e);row.addView(info,new LinearLayout.LayoutParams(0,-2,1));
            }else row.addView(play,new LinearLayout.LayoutParams(0,-2,1));
            Button star=button(e.favorite?"★":"☆",()->{
                if(!writable)return;boolean old=e.favorite;e.favorite=!old;if(!persist())e.favorite=old;render();
            });star.setContentDescription(e.favorite?"Remover dos favoritos":"Adicionar aos favoritos");add(row,star);
            Button more=button("···",()->entryMenu(e));more.setContentDescription("Gerenciar "+e.name);add(row,more);catalog.addView(row,line);
        }
        if(rows.size()>until)add(catalog,button("Mostrar mais",()->{visibleLimit+=80;render();}));
    }
    private void bStyle(Button b,boolean active){b.setTextColor(active?ACCENT:TEXT);}
    private void message(String s){if(status!=null)status.setText(s);}
    private boolean persist(){
        if(!writable)return false;
        try{store.write(entries);return true;}catch(Exception ex){message("Falha ao salvar. A cópia anterior foi preservada.");return false;}
    }
    private boolean admin(){if(!writable){message("Alterações bloqueadas: biblioteca indisponível.");return false;}return true;}
    private void entryMenu(LibraryCore.Entry e){
        String[] choices=LibraryCore.live(e)?new String[]{"Reproduzir desde o início","Ver programação","Vincular ID do guia","Remover da biblioteca"}:new String[]{"Reproduzir desde o início","Remover da biblioteca"};
        new AlertDialog.Builder(this).setTitle(e.name).setItems(choices,(d,n)->{
            if(n==0){choose(e,0);}
            else if(LibraryCore.live(e)&&n==1){programmeDialog(e);}
            else if(LibraryCore.live(e)&&n==2){channelIdDialog(e);}
            else if(admin())new AlertDialog.Builder(this).setMessage("Remover esta fonte e seu progresso local?").setNegativeButton("Cancelar",null)
                .setPositiveButton("Remover",(x,y)->{if(current==e)stop(true);int i=entries.indexOf(e);if(i<0)return;entries.remove(i);if(!persist())entries.add(i,e);render();}).show();
        }).show();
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
        Spinner cat=spinner(new String[]{"TV ao vivo","Filmes","Séries","Esportes","Infantil","Rádios","A revisar"});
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
                    if(export)intent.putExtra(Intent.EXTRA_TITLE,"UltraTV-backup.utvb");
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
    private void openFile(){
        if(!admin()||busy)return;
        try{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");startActivityForResult(i,PICK);}
        catch(ActivityNotFoundException ex){message("Seletor de arquivos indisponível nesta TV. Use lista HTTPS.");}
    }
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(req==BACKUP_EXPORT||req==BACKUP_IMPORT){handleBackup(req,result,data);return;}
        if(req==GUIDE_PICK){
            if(result==RESULT_OK&&data!=null&&data.getData()!=null&&!busy){
                Uri uri=data.getData();guideImport(()->{try(InputStream in=getContentResolver().openInputStream(uri)){return GuideCore.parse(in);}},null);
            }return;
        }
        if(req==PICK&&result==RESULT_OK&&data!=null&&data.getData()!=null&&admin()&&!busy){
            Uri uri=data.getData();importAsync(()->{try(InputStream in=getContentResolver().openInputStream(uri)){return LibraryCore.parse(readBounded(in),null);}});
        }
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
    private void importAsync(Callable<List<LibraryCore.Entry>> task){
        busy=true;message("Revisando lista…");worker.submit(()->{
            try{List<LibraryCore.Entry> rows=task.call();runOnUiThread(()->{busy=false;if(!isFinishing()&&!isDestroyed()&&foreground)review(rows);else message("Importação interrompida; revise novamente.");});}
            catch(Exception e){runOnUiThread(()->{busy=false;message("Não foi possível importar. Verifique formato, limites e conexão.");});}
        });
    }
    private void review(List<LibraryCore.Entry> rows){
        if(!admin())return;LibraryCore.Plan p=LibraryCore.plan(entries,rows);
        if(p.fresh.isEmpty()){message("Nenhuma fonte nova. Duplicatas ignoradas: "+p.duplicates);return;}
        if((long)entries.size()+p.fresh.size()>LibraryCore.MAX_ITEMS){message("Limite total de 10.000 fontes.");return;}
        new AlertDialog.Builder(this).setTitle("Revisar importação").setMessage(p.fresh.size()+" novas fontes • "+p.duplicates+" duplicadas • "+p.http+" HTTP.\nConfirme que você tem autorização para acessar estas fontes. Dados existentes não serão substituídos.")
            .setNegativeButton("Cancelar",null).setPositiveButton("Confirmo e adicionar",(d,n)->{
                LibraryCore.Plan again=LibraryCore.plan(entries,rows);if(entries.size()+again.fresh.size()>LibraryCore.MAX_ITEMS||!admin())return;
                int old=entries.size();entries.addAll(again.fresh);
                if(!persist()){entries.subList(old,entries.size()).clear();return;}
                filter="Todos";render();message(again.fresh.size()+" fontes adicionadas.");
            }).show();
    }
    private void choose(LibraryCore.Entry e){choose(e,e.position);}
    private void choose(LibraryCore.Entry e,long pos){
        if(LibraryCore.cleartext(e.url))new AlertDialog.Builder(this).setTitle("Conexão HTTP sem criptografia").setMessage("Este endereço transmite dados sem proteção HTTPS. Use apenas uma fonte autorizada e de confiança. Não utilize senhas ou dados sensíveis em HTTP. Autorizar somente esta reprodução?")
            .setNegativeButton("Cancelar",null).setPositiveButton("Reproduzir HTTP",(d,n)->start(e,pos,true,false)).show();
        else start(e,pos,false,false);
    }
    private void createPlayer(boolean allowHttp,boolean qa){
        allowHttpForCurrent=allowHttp;qaMode=qa;
        DefaultHttpDataSource.Factory http=new DefaultHttpDataSource.Factory().setUserAgent("UltraTV-Android/0.67")
            .setAllowCrossProtocolRedirects(false).setConnectTimeoutMs(10000).setReadTimeoutMs(15000);
        DefaultDataSource.Factory regular=new DefaultDataSource.Factory(this,http);
        ResolvingDataSource.Factory secure=new ResolvingDataSource.Factory(regular,spec->{
            String u=spec.uri.toString();
            if(qaMode&&u.startsWith("asset:///media/"))return spec;
            if(!LibraryCore.permitted(u,allowHttpForCurrent))throw new IOException("Fonte ou segmento não autorizado");
            return spec;
        });
        player=new ExoPlayer.Builder(this).setMediaSourceFactory(new DefaultMediaSourceFactory(secure)).build();
        player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),true);
        video.setPlayer(player);
        player.addListener(new Player.Listener(){
            @Override public void onPlaybackStateChanged(int state){
                if(player==null)return;
                if(state==Player.STATE_BUFFERING)message("Carregando transmissão…");
                if(state==Player.STATE_READY){message(player.getPlayWhenReady()?"Reproduzindo":"Pausado");if(player.getDuration()>0&&startPosition>player.getDuration()-2000)player.seekTo(0);startPosition=0;}
                if(state==Player.STATE_ENDED&&!endedHandled){endedHandled=true;if(!qaMode&&current!=null){current.position=0;persist();}message("Reprodução concluída.");if(!qaMode&&!pipMode)nextEpisode();}
            }
            @Override public void onRenderedFirstFrame(){frameRendered=true;}
            @Override public void onIsPlayingChanged(boolean playing){if(playing){activeStarted=true;message("Reproduzindo");}}
            @Override public void onPlayerError(PlaybackException error){message("Falha no player. Verifique rede, fonte ou formato.");if(foreground&&player!=null&&player.getPlayWhenReady())scheduleRetry();}
        });
    }
    private void start(LibraryCore.Entry e,long pos,boolean http,boolean qa){
        if(!qa&&!LibraryCore.permitted(e.url,http)){message("Fonte inválida.");return;}
        stop(false);generation++;current=e;startPosition=Math.max(0,pos);qaMode=qa;activeStarted=false;frameRendered=false;endedHandled=false;retry=0;lastSaved=-1;lastProgress=0;stallSince=SystemClock.elapsedRealtime();healthySince=0;
        playerBox.setVisibility(View.VISIBLE);title.setText(e.name);createPlayer(http,qa);
        MediaItem.Builder item=new MediaItem.Builder().setUri(Uri.parse(e.url));
        String kind="auto".equals(e.format)?LibraryCore.format(e.url):e.format;
        if("hls".equals(kind))item.setMimeType(MimeTypes.APPLICATION_M3U8);
        if("dash".equals(kind))item.setMimeType(MimeTypes.APPLICATION_MPD);
        player.setMediaItem(item.build(),startPosition);player.prepare();player.play();video.requestFocus();
    }
    private void remember(boolean force){
        if(qaMode||player==null||current==null||!activeStarted||!entries.contains(current)||player.isCurrentMediaItemLive()||player.getPlaybackState()==Player.STATE_ENDED||endedHandled)return;
        long t=player.getCurrentPosition(),duration=player.getDuration();
        if(!LibraryCore.shouldSavePosition(t,duration,lastSaved,force))return;
        if(!("Filmes".equals(current.category)||"Séries".equals(current.category)))return;
        long previous=current.position;current.position=t;if(persist())lastSaved=t;else current.position=previous;
    }
    private void stop(boolean refresh){
        remember(true);if(fullscreen)toggleFullscreen();generation++;retryScheduled=false;waitingNetwork=false;
        if(player!=null){ExoPlayer old=player;player=null;video.setPlayer(null);old.release();}
        current=null;qaMode=false;allowHttpForCurrent=false;activeStarted=false;frameRendered=false;
        if(playerBox!=null)playerBox.setVisibility(View.GONE);
        if(refresh){render();message("Reprodução encerrada.");focusPrimary();}
    }
    private boolean online(){
        try{ConnectivityManager cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);NetworkCapabilities caps=cm.getNetworkCapabilities(cm.getActiveNetwork());return caps!=null&&caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);}
        catch(Exception ex){return false;}
    }
    private void scheduleRetry(){
        if(player==null||retryScheduled||!foreground||!player.getPlayWhenReady())return;
        if(!qaMode&&!online()){waitingNetwork=true;message("Sem internet. Aguardando conexão.");return;}
        if(retry>=3){message("Limite de reconexão atingido. Pressione Reconectar.");return;}
        waitingNetwork=false;retryScheduled=true;final int g=generation;long delay=new long[]{2000,5000,10000}[retry++];
        handler.postDelayed(()->{
            if(g!=generation)return;retryScheduled=false;
            if(player==null||!foreground||!player.getPlayWhenReady()){retry=Math.max(0,retry-1);return;}
            if(!qaMode&&!online()){retry=Math.max(0,retry-1);waitingNetwork=true;return;}
            if(player.getPlaybackState()==Player.STATE_READY&&player.isPlaying())return;
            player.prepare();player.play();stallSince=SystemClock.elapsedRealtime();
        },delay);
    }
    private void manualReconnect(){if(player!=null){generation++;retryScheduled=false;retry=0;waitingNetwork=false;player.prepare();player.play();stallSince=SystemClock.elapsedRealtime();}}
    private final Runnable heartbeat=new Runnable(){@Override public void run(){
        if(foreground&&SystemClock.elapsedRealtime()-lastGuideTick>=30000){lastGuideTick=SystemClock.elapsedRealtime();refreshGuideLabels();}
        if(player!=null&&foreground){
            remember(false);long now=SystemClock.elapsedRealtime(),pos=player.getCurrentPosition();
            if(waitingNetwork&&online()&&player.getPlayWhenReady())scheduleRetry();
            if(player.isPlaying()&&Math.abs(lastProgress-pos)>100){lastProgress=pos;if(healthySince==0)healthySince=now;if(now-healthySince>30000)retry=0;stallSince=now;}
            else if(player.getPlayWhenReady()&&player.getPlaybackState()==Player.STATE_BUFFERING&&now-stallSince>12000){healthySince=0;scheduleRetry();stallSince=now;}
            else if(!player.getPlayWhenReady()){healthySince=0;stallSince=now;}
        }
        handler.postDelayed(this,2000);
    }};
    private void nextEpisode(){
        if(current==null||qaMode)return;
        LibraryCore.Entry next=LibraryCore.nextEpisode(current,entries);
        if(next==null){message("Próximo episódio não identificado com segurança.");return;}
        choose(next);
    }
    private void trackDialog(int type,String heading){
        if(player==null)return;
        List<String> names=new ArrayList<>();List<TrackSelectionOverride> choices=new ArrayList<>();
        names.add(type==C.TRACK_TYPE_TEXT?"Automático / padrão":"Automático");choices.add(null);
        if(type==C.TRACK_TYPE_TEXT){names.add("Desativar legendas");choices.add(null);}
        for(Tracks.Group group:player.getCurrentTracks().getGroups())if(group.getType()==type)
            for(int i=0;i<group.length;i++)if(group.isTrackSupported(i)){
                Format f=group.getTrackFormat(i);String label=type==C.TRACK_TYPE_VIDEO?(f.height>0?f.height+"p":"Vídeo")+(f.bitrate>0?" • "+f.bitrate/1000+" kbps":""):(f.label!=null?f.label:f.language!=null?f.language:"Faixa "+(i+1));
                names.add(label+(group.isTrackSelected(i)?" • ativa":""));choices.add(new TrackSelectionOverride(group.getMediaTrackGroup(),i));
            }
        final int g=generation;new AlertDialog.Builder(this).setTitle(heading).setItems(names.toArray(new String[0]),(d,index)->{
            if(player==null||g!=generation)return;
            TrackSelectionParameters.Builder p=player.getTrackSelectionParameters().buildUpon().clearOverridesOfType(type).setTrackTypeDisabled(type,type==C.TRACK_TYPE_TEXT&&index==1);
            if(choices.get(index)!=null)p.addOverride(choices.get(index));
            player.setTrackSelectionParameters(p.build());message(heading+": "+names.get(index));
        }).setNegativeButton("Fechar",null).show();
    }
    private void qaDialog(){new AlertDialog.Builder(this).setTitle("Teste com mídia sintética").setItems(new String[]{"MP4 local","HLS duas qualidades","DASH local"},(d,n)->startQa(n)).setNegativeButton("Fechar",null).show();}
    void startQa(int n){
        String[] path={"qa.mp4","hls/master.m3u8","dash/manifest.mpd"},format={"file","hls","dash"};
        if(n<0||n>=path.length)return;start(new LibraryCore.Entry("UltraTV QA "+format[n],"asset:///media/"+path[n],"","Filmes",format[n],""),0,false,true);
    }
    void qaRepeat(){if(qaMode&&player!=null)player.setRepeatMode(Player.REPEAT_MODE_ONE);}
    long qaPosition(){return player==null?-1:player.getCurrentPosition();}
    boolean qaHasFrame(){return frameRendered&&player!=null&&player.getCurrentPosition()>250;}
    boolean qaHasError(){return player!=null&&player.getPlayerError()!=null;}
    @Override protected void onStart(){super.onStart();foreground=true;refreshGuideLabels();}
    @Override protected void onStop(){foreground=false;if(player!=null){remember(true);player.pause();}super.onStop();}
    @Override public void onBackPressed(){if(fullscreen){toggleFullscreen();return;}if(player!=null){stop(true);return;}super.onBackPressed();}
    @Override protected void onDestroy(){clearBackupPass();handler.removeCallbacksAndMessages(null);stop(false);worker.shutdownNow();super.onDestroy();}
}
