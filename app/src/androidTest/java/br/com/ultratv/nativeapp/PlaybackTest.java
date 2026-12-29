package br.com.ultratv.nativeapp;

import android.os.SystemClock;
import androidx.media3.common.util.UnstableApi;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
@UnstableApi
public class PlaybackTest {
    private void decodeAndAdvance(int index) {
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->a.startQa(index));
            AtomicBoolean pass=new AtomicBoolean(false),error=new AtomicBoolean(false);
            long deadline=SystemClock.elapsedRealtime()+25000;
            while(SystemClock.elapsedRealtime()<deadline&&!pass.get()&&!error.get()){
                scenario.onActivity(a->{pass.set(a.qaHasFrame());error.set(a.qaHasError());});SystemClock.sleep(200);
            }
            assertFalse("O motor reportou erro de reprodução",error.get());
            assertTrue("Primeiro quadro não renderizado ou o relógio do player não avançou",pass.get());
        }
    }
    private android.widget.Button button(android.view.View v,String label){
        if(v instanceof android.widget.Button&&(label.contentEquals(((android.widget.Button)v).getText())||label.equals(v.getContentDescription())))return (android.widget.Button)v;
        if(v instanceof android.view.ViewGroup){android.view.ViewGroup g=(android.view.ViewGroup)v;for(int i=0;i<g.getChildCount();i++){android.widget.Button b=button(g.getChildAt(i),label);if(b!=null)return b;}}
        return null;
    }
    private org.json.JSONObject rc10Page(int p,int total,org.json.JSONObject... items)throws Exception{
        org.json.JSONArray a=new org.json.JSONArray();for(org.json.JSONObject item:items)a.put(item);
        return new org.json.JSONObject().put("page",p).put("total_pages",total).put("results",a);
    }
    private org.json.JSONObject rc10Work(int id)throws Exception{
        return new org.json.JSONObject().put("id",id).put("title","Aurora QA").put("release_date","2021-01-01").put("overview","Sinopse de teste "+id).put("poster_path","/qa.jpg")
            .put("videos",new org.json.JSONObject().put("results",new org.json.JSONArray().put(new org.json.JSONObject().put("key","abcdefghijk").put("official",true).put("site","YouTube").put("type","Trailer").put("iso_639_1","pt"))));
    }
    @Test public void rc10MetadataSearchOutcomes()throws Exception{
        MetadataCore.Query q=new MetadataCore.Query("Aurora QA (2021)",false);
        org.json.JSONObject one=rc10Work(41),two=rc10Work(42);
        assertEquals(MetadataCore.SearchState.MATCH,MetadataCore.search(q,java.util.Arrays.asList(rc10Page(1,2,one),rc10Page(2,2,one))).state);
        assertEquals(MetadataCore.SearchState.AMBIGUOUS,MetadataCore.search(q,java.util.Arrays.asList(rc10Page(1,2,one),rc10Page(2,2,two))).state);
        assertEquals(MetadataCore.SearchState.TOO_BROAD,MetadataCore.search(q,java.util.Collections.singletonList(rc10Page(1,5,one))).state);
        assertEquals(MetadataCore.SearchState.INCOMPLETE,MetadataCore.search(q,java.util.Collections.singletonList(rc10Page(1,2,one))).state);
        assertEquals(MetadataCore.SearchState.NO_MATCH,MetadataCore.search(q,java.util.Collections.singletonList(rc10Page(1,0).put("total_results",0))).state);
        assertEquals(MetadataCore.SearchState.INCOMPLETE,MetadataCore.search(q,java.util.Collections.singletonList(rc10Page(1,0))).state);
        assertEquals(MetadataCore.SearchState.INCOMPLETE,MetadataCore.search(q,java.util.Arrays.asList(rc10Page(1,2,one,two),new org.json.JSONObject().put("total_pages",2))).state);
        org.json.JSONObject blank=one.put("overview",org.json.JSONObject.NULL).put("genres",new org.json.JSONArray().put(new org.json.JSONObject().put("name",org.json.JSONObject.NULL)));
        assertTrue(MetadataCore.clean(blank,"overview").isEmpty());
        assertTrue(MetadataCore.description(blank,false,new org.json.JSONObject().put("overview","Fallback QA")).contains("Sinopse em inglês: Fallback QA"));
        assertFalse(MetadataCore.description(blank,false).contains("null"));
        assertFalse(MetadataCore.sameProvider(0,0));assertFalse(MetadataCore.sameProvider(41,42));assertTrue(MetadataCore.sameProvider(41,41));
    }
    @Test public void rc10MetadataCacheRecovery()throws Exception{
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        TitleMetadata metadata=new TitleMetadata(ctx);String profile="qa-rc10-cache",other="qa-rc10-cache-other";
        MetadataCore.Query q=new MetadataCore.Query("Aurora QA (2021)",false,"cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc");
        byte[] art;
        android.graphics.Bitmap fixture=android.graphics.Bitmap.createBitmap(16,24,android.graphics.Bitmap.Config.ARGB_8888);
        try(java.io.ByteArrayOutputStream buffer=new java.io.ByteArrayOutputStream()){assertTrue(fixture.compress(android.graphics.Bitmap.CompressFormat.JPEG,80,buffer));art=buffer.toByteArray();}finally{fixture.recycle();}
        try{
            metadata.disable(profile);metadata.clear(profile);metadata.disable(other);metadata.clear(other);
            metadata.enable(profile,"qa_fixture_not_a_real_provider_token_1234567890");
            metadata.enable(other,"qa_fixture_not_a_real_provider_token_1234567890");
            TitleMetadata.ManualProbe first=(url,token)->url.contains("/search/")?rc10Page(1,1,rc10Work(41)):rc10Work(41);
            TitleMetadata.Result initial=metadata.lookup(profile,q,()->true,false,first,path->art);
            assertNotNull(initial.poster);initial.poster.recycle();assertTrue(initial.description.contains("41"));
            TitleMetadata.Result saved=metadata.lookup(profile,q,()->true,false,(url,t)->{fail("Cache fresco não consulta API");return null;},path->{fail("Cache fresco não baixa capa");return null;});
            assertNotNull(saved.poster);saved.poster.recycle();
            TitleMetadata.Result stale=metadata.lookup(profile,q,()->true,true,first,path->{throw new java.io.IOException("synthetic");});
            assertTrue(stale.stale);assertNotNull(stale.poster);stale.poster.recycle();assertEquals(1,metadata.coverage(profile).posters);
            assertEquals(0,metadata.coverage(other).total);
            TitleMetadata.Result changed=metadata.lookup(profile,q,()->true,true,(url,t)->url.contains("/search/")?rc10Page(1,1,rc10Work(42)):rc10Work(42),path->null);
            assertNull(changed.poster);assertFalse(changed.stale);assertTrue(changed.description.contains("42"));assertEquals(0,metadata.coverage(profile).posters);
            TitleMetadata.Result uncertain=metadata.lookup(other,q,()->true,true,(url,t)->rc10Page(1,6),path->null);
            assertTrue(uncertain.description.contains("ampla"));assertEquals(0,metadata.coverage(other).total);
            TitleMetadata.Result empty=metadata.lookup(other,q,()->true,true,(url,t)->rc10Page(1,0).put("total_results",0),path->null);
            assertTrue(empty.description.contains("Nenhuma"));assertEquals(1,metadata.coverage(other).unmatched);
            TitleMetadata.Result fixed=metadata.lookup(other,q,()->true,true,first,path->art);
            assertNotNull(fixed.poster);fixed.poster.recycle();assertEquals(1,metadata.coverage(other).matched);
            assertNull(metadata.lookup(other,q,()->false,true,first,path->art));
        }finally{metadata.disable(profile);metadata.clear(profile);metadata.disable(other);metadata.clear(other);metadata.close();}
    }
    @Test public void metadataMatchingAndIntroRules() throws Exception {
        org.json.JSONObject row=new org.json.JSONObject().put("id",101).put("title","História QA").put("original_title","QA Story").put("release_date","2021-05-12").put("overview","Sinopse sintética").put("vote_average",8.1).put("vote_count",4);
        org.json.JSONObject other=new org.json.JSONObject().put("id",102).put("title","História QA").put("release_date","2023-05-12");
        org.json.JSONObject results=new org.json.JSONObject().put("page",1).put("results",new org.json.JSONArray().put(row).put(other)).put("total_pages",1);
        MetadataCore.Query query=new MetadataCore.Query("Historia QA (2021) [L] [HDR]",false);
        assertEquals("2021",query.year);assertEquals(101,MetadataCore.match(query,results).getInt("id"));
        assertNull(MetadataCore.match(new MetadataCore.Query("História QA",false),results));
        assertNull(MetadataCore.match(new MetadataCore.Query("História QA (2022)",false),results));
        assertNull(MetadataCore.match(new MetadataCore.Query("História QA (2021)",true),results));
        assertTrue(MetadataCore.description(row,false).contains("Sinopse sintética"));
        assertTrue(MetadataCore.posterPath("/poster_qa.jpg"));assertFalse(MetadataCore.posterPath("/../private.jpg"));
        assertFalse(MetadataCore.posterPath("https://example.test/a.jpg"));
        assertEquals(90000L,IntroCore.target(0,180000,true,0,90));
        assertEquals(-1L,IntroCore.target(90000,180000,true,0,90));
        assertEquals(-1L,IntroCore.target(0,90000,true,0,90));
        assertEquals(-1L,IntroCore.target(2000,180000,false,0,90));
        assertEquals(-1L,IntroCore.target(4000,180000,true,5,90));
        assertEquals(12000L,IntroCore.target(5000,180000,true,5,12));
        assertFalse(IntroCore.valid(10,9));assertFalse(IntroCore.valid(0,601));
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        TitleMetadata metadata=new TitleMetadata(ctx);String profile="qa-metadata-fixture";
        try{
            assertFalse(metadata.enabled(profile));metadata.enable(profile,"qa_fixture_not_a_real_provider_token_1234567890");assertTrue(metadata.enabled(profile));
            // Only exercise token storage and local cache. No requests to TMDB.
            assertNull(metadata.lookup(profile,new MetadataCore.Query("",false)));
            metadata.disable(profile);assertFalse(metadata.enabled(profile));
        }finally{metadata.disable(profile);metadata.clear(profile);metadata.close();}
    }

    @Test public void rc8MetadataCoverageAndAutoOpeningRules() throws Exception {
        org.json.JSONObject exact=new org.json.JSONObject().put("id",201).put("title","QA Aurora").put("release_date","2021-01-01");
        org.json.JSONObject other=new org.json.JSONObject().put("id",202).put("title","Outra obra").put("release_date","2021-01-01");
        org.json.JSONObject page1=new org.json.JSONObject().put("page",1).put("total_pages",2).put("results",new org.json.JSONArray().put(other));
        org.json.JSONObject page2=new org.json.JSONObject().put("page",2).put("total_pages",2).put("results",new org.json.JSONArray().put(exact));
        MetadataCore.Query q=new MetadataCore.Query("QA Aurora (2021) [4K] (DUBLADO)",false);
        assertEquals("QA Aurora",q.title);assertEquals("2021",q.year);
        assertNull(MetadataCore.match(q,page1));
        assertEquals(201,MetadataCore.match(q,java.util.Arrays.asList(page1,page2)).getInt("id"));
        assertNull(MetadataCore.match(q,java.util.Arrays.asList(page2,page1)));
        org.json.JSONObject duplicate=new org.json.JSONObject().put("id",203).put("title","QA Aurora").put("release_date","2021-01-01");
        page1.getJSONArray("results").put(duplicate);assertNull(MetadataCore.match(q,java.util.Arrays.asList(page1,page2)));
        assertTrue(new MetadataCore.Query("https://example.test/private",false).title.isEmpty());
        org.json.JSONObject en=new org.json.JSONObject().put("key","abcdefghijk").put("official",true).put("site","YouTube").put("type","Trailer").put("iso_639_1","en");
        org.json.JSONObject br=new org.json.JSONObject().put("key","xyzABCDEFGH").put("official",true).put("site","YouTube").put("type","Trailer").put("iso_639_1","pt").put("iso_3166_1","BR");
        org.json.JSONObject unofficial=new org.json.JSONObject().put("key","zzzzzzzzzzz").put("official",false).put("site","YouTube").put("type","Trailer").put("iso_639_1","pt");
        org.json.JSONObject detail=new org.json.JSONObject().put("videos",new org.json.JSONObject().put("results",new org.json.JSONArray().put(unofficial).put(en).put(br)));
        assertEquals("xyzABCDEFGH",MetadataCore.officialTrailer(detail));assertFalse(MetadataCore.trailerKey("https://evil.test"));
        assertTrue(MetadataCore.description(exact,false,new org.json.JSONObject().put("overview","Synthetic plot")).contains("Sinopse em inglês"));
        assertEquals(12000L,IntroCore.autoTarget(6000,180000,true,5,12,true,true,false));
        assertEquals(-1L,IntroCore.autoTarget(10000,180000,true,5,12,true,true,false));
        assertEquals(-1L,IntroCore.autoTarget(6000,180000,true,5,12,true,false,false));
        assertEquals(-1L,IntroCore.autoTarget(6000,180000,true,5,12,true,true,true));
        assertEquals(-1L,IntroCore.autoTarget(6000,180000,true,5,12,false,true,false));
        android.net.Uri local=android.net.Uri.parse("content://qa/clip.mp4");
        assertTrue(LocalPreview.allowed(local,"video/mp4"));assertFalse(LocalPreview.allowed(local,"application/x-mpegURL"));
        assertFalse(LocalPreview.allowed(android.net.Uri.parse("https://example.test/clip.mp4"),"video/mp4"));
        assertFalse(LocalPreview.permittedData(local,android.net.Uri.parse("content://qa/other.mp4")));
        assertTrue(LocalPreview.permittedData(local,local));assertEquals(20000L,LocalPreview.MAX_MS);
    }

    @Test public void rc9MetadataHealthAndManualLinks() throws Exception {
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        TitleMetadata metadata=new TitleMetadata(ctx);String profile="qa-rc9-health",other="qa-rc9-other";
        String fixture="qa_fixture_not_a_real_provider_token_1234567890";
        String second="qa_fixture_not_a_real_provider_token_9876543210";
        String identityA=String.format(java.util.Locale.ROOT,"%064d",1),identityB=String.format(java.util.Locale.ROOT,"%064d",2);
        MetadataCore.Query q=new MetadataCore.Query("Aurora QA (2021)",false,identityA);
        MetadataCore.Query duplicate=new MetadataCore.Query("Aurora QA (2021)",false,identityB);
        android.content.SharedPreferences prefs=ctx.getSharedPreferences("tmdb_private_v1",android.content.Context.MODE_PRIVATE);
        try{
            metadata.disable(profile);metadata.clear(profile);metadata.disable(other);metadata.clear(other);
            assertEquals(MetadataHealth.State.INVALID_FORMAT,metadata.verifyAndEnable(profile,"bad",()->true,t->{fail("Token inválido não deve acessar a rede");return MetadataHealth.State.VERIFIED;}));
            assertEquals(MetadataHealth.State.VERIFIED,metadata.verifyAndEnable(profile,"Bearer "+fixture,()->true,t->{assertEquals(fixture,t);return MetadataHealth.State.VERIFIED;}));
            assertTrue(metadata.enabled(profile));String encrypted=prefs.getString(profile,"");assertFalse(encrypted.contains(fixture));
            assertEquals(MetadataHealth.State.UNAUTHORIZED,metadata.verifyAndEnable(profile,second,()->true,t->MetadataHealth.State.UNAUTHORIZED));
            assertEquals(encrypted,prefs.getString(profile,""));
            assertEquals(MetadataHealth.State.CANCELLED,metadata.verifyAndEnable(profile,second,()->false,t->{fail("Cancelado");return MetadataHealth.State.VERIFIED;}));
            assertEquals(encrypted,prefs.getString(profile,""));
            assertEquals(0,metadata.coverage(profile).total);
            assertTrue(q.canLink());assertNotEquals(q.metadataKey(),duplicate.metadataKey());
            assertEquals(-1,metadata.linkedId(profile,q));assertEquals(-1,metadata.linkedId(other,q));
            TitleMetadata.ManualChoice candidate=metadata.probeManual(profile,q,101,()->true,(url,token)->{
                assertTrue(url.endsWith("/movie/101?language=pt-BR"));assertEquals(fixture,token);
                assertFalse(url.contains("Aurora"));return new org.json.JSONObject().put("id",101).put("title","Aurora QA").put("release_date","2021-01-01");
            });
            assertNotNull(candidate);assertTrue(candidate.label.contains("2021"));assertEquals(-1,metadata.linkedId(profile,q));
            assertTrue(metadata.saveManual(candidate,()->true));assertEquals(101,metadata.linkedId(profile,q));
            assertEquals(-1,metadata.linkedId(profile,duplicate));assertEquals(-1,metadata.linkedId(other,q));
            assertNull(metadata.probeManual(profile,q,101,()->true,(url,t)->new org.json.JSONObject().put("id",101).put("title","QA").put("adult",true)));
            metadata.removeManual(profile,q);assertEquals(-1,metadata.linkedId(profile,q));
            assertTrue(metadata.saveManual(candidate,()->true));
            metadata.disable(profile);assertFalse(metadata.saveManual(candidate,()->true));metadata.clear(profile);
            assertEquals(-1,metadata.linkedId(profile,q));assertEquals(0,metadata.coverage(profile).total);
        }finally{metadata.disable(profile);metadata.clear(profile);metadata.disable(other);metadata.clear(other);metadata.close();}
    }

    @Test public void rc8LocalPreviewDecodesMutedSyntheticVideo() throws Exception {
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT>=29);
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        android.content.ContentResolver resolver=ctx.getContentResolver();
        android.content.ContentValues values=new android.content.ContentValues();
        values.put(android.provider.MediaStore.Video.Media.DISPLAY_NAME,"UltraCine-preview-qa-"+System.nanoTime()+".mp4");
        values.put(android.provider.MediaStore.Video.Media.MIME_TYPE,"video/mp4");
        values.put(android.provider.MediaStore.Video.Media.IS_PENDING,1);
        android.net.Uri uri=resolver.insert(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI,values);assertNotNull(uri);
        final LocalPreview[] local={null};
        try{
            try(java.io.InputStream in=ctx.getAssets().open("media/qa.mp4");java.io.OutputStream out=resolver.openOutputStream(uri)){
                assertNotNull(out);byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
            }
            android.content.ContentValues ready=new android.content.ContentValues();ready.put(android.provider.MediaStore.Video.Media.IS_PENDING,0);resolver.update(uri,ready,null,null);
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
                try{
                    scenario.onActivity(a->{
                        android.widget.LinearLayout host=new android.widget.LinearLayout(a);host.setOrientation(android.widget.LinearLayout.VERTICAL);
                        android.widget.TextView status=new android.widget.TextView(a);host.addView(status);
                        a.addContentView(host,new android.view.ViewGroup.LayoutParams(-1,250));
                        local[0]=new LocalPreview(a);host.postDelayed(()->local[0].play(host,uri,180,status),200);
                    });
                    java.util.concurrent.atomic.AtomicBoolean decoded=new java.util.concurrent.atomic.AtomicBoolean(false);
                    long end=SystemClock.elapsedRealtime()+12000;
                    while(SystemClock.elapsedRealtime()<end&&!decoded.get()){scenario.onActivity(a->decoded.set(local[0]!=null&&local[0].qaHasMutedFrame()));if(!decoded.get())SystemClock.sleep(100);}
                    assertTrue("Prévia deve decodificar quadro local sem faixa de áudio",decoded.get());
                }finally{scenario.onActivity(a->{if(local[0]!=null)local[0].stop();});}
            }
        }finally{resolver.delete(uri,null,null);}
    }

    @Test public void navigation(){
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->{
                android.view.View root=a.getWindow().getDecorView();
                android.widget.Button home=button(root,"Início"),series=button(root,"Séries"),list=button(root,"Favoritos"),settings=button(root,"Configurações");
                assertNotNull(home);assertNotNull(series);assertNotNull(list);assertNotNull(settings);assertTrue(home.isSelected());
                assertNull(button(root,"TV ao vivo"));assertNull(button(root,"Agenda"));assertNull(button(root,"Carregar lista oficial • Brasil"));
                series.performClick();assertTrue(series.isSelected());assertFalse(home.isSelected());list.performClick();assertTrue(list.isSelected());
                a.onBackPressed();assertTrue(home.isSelected());
                String[] ordered={"Início","Filmes","Séries","Desenhos","Animes","Doramas"};assertArrayEquals(ordered,a.qaPrimaryLabels());assertEquals(list.getParent(),settings.getParent());assertNull(button(root,"Rádios"));assertNull(button(root,"Esportes"));if(!tv(a))assertTrue("Categorias completas visíveis sem deslizar",a.qaPrimaryTabsVisible());
            });
        }
    }
    @Test public void cinemaLayoutKeepsHorizontalNavigationAndTools(){
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->{
                android.view.View root=a.getWindow().getDecorView();
                android.widget.Button home=button(root,"Filmes"),live=button(root,"Filmes");
                assertNotNull(home);assertNotNull(live);
                assertEquals(android.widget.LinearLayout.HORIZONTAL,((android.widget.LinearLayout)home.getParent()).getOrientation());
                live.performClick();assertTrue(live.isSelected());
                assertNull(button(root,"Carregar lista oficial • Brasil"));
                a.startQa(0);
                assertTrue(button(root,"Ajustes do player").isShown());assertTrue(button(root,"Diagnóstico").isShown());
                assertNull(button(root,"Ultra Audio"));assertNull(button(root,"Ultra Network"));
                button(root,"Tela cheia").performClick();assertFalse(home.isShown());
                a.onBackPressed();assertTrue(home.isShown());assertTrue(live.isSelected());
                button(root,"Parar").performClick();assertFalse(button(root,"Tela cheia").isShown());
                home.performClick();assertTrue(home.isSelected());
            });
        }
    }
    @Test public void recentChannelHistoryIsEncryptedAndLocal() throws Exception{
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        SecureLibrary store=new SecureLibrary(ctx);
        java.util.List<LibraryCore.Entry> before=store.read();
        try{
            LibraryCore.Entry a=new LibraryCore.Entry("QA Recentes","https://example.test/recent","","TV ao vivo","auto","");a.lastPlayed=System.currentTimeMillis();a.favorite=true;
            store.write(java.util.Collections.singletonList(a));
            java.util.List<LibraryCore.Entry> loaded=store.read();assertEquals(a.lastPlayed,loaded.get(0).lastPlayed);assertTrue(loaded.get(0).favorite);
            assertEquals(1,RecentCore.channels(loaded,null,System.currentTimeMillis()).size());
            byte[] backup=BackupCodec.seal(loaded,"Frase de QA somente".toCharArray());
            assertEquals(0,BackupCodec.open(backup,"Frase de QA somente".toCharArray()).get(0).lastPlayed);
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
                scenario.onActivity(activity->{android.view.View root=activity.getWindow().getDecorView();assertNull(button(root,"Canais recentes"));button(root,"Favoritos").performClick();assertFalse(containsText(root,"QA Recentes"));button(root,"Início").performClick();assertFalse(containsText(root,"QA Recentes"));});
            }
        }finally{store.write(before);}
    }
    @Test public void fullscreenReturnsToNavigation(){
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->{
                android.view.View root=a.getWindow().getDecorView();
                android.widget.Button home=button(root,"Filmes");
                assertNotNull(home);home.performClick();
                a.startQa(0);
                android.widget.Button full=button(root,"Tela cheia");
                assertNotNull(full);full.performClick();assertFalse(home.isShown());assertEquals("Sair da tela cheia",full.getText().toString());
                a.onBackPressed();assertTrue(home.isShown());assertTrue(home.isSelected());
                android.widget.Button stop=button(root,"Parar");assertNotNull(stop);stop.performClick();
                assertTrue(home.isShown());assertTrue(home.isSelected());assertFalse(full.isShown());
            });
        }
    }
    @Test public void backupRoundTripOnAndroid() throws Exception{
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT>=26);
        char[] pass="Frase técnica de teste".toCharArray();
        LibraryCore.Entry e=new LibraryCore.Entry("QA","https://example.test/fixture","Cinema","Filmes","file","qa");
        e.favorite=true;e.position=5500;
        byte[] result=BackupCodec.seal(java.util.Collections.singletonList(e),pass);
        LibraryCore.Entry restored=BackupCodec.open(result,pass).get(0);
        assertEquals(e.url,restored.url);assertTrue(restored.favorite);assertEquals(5500L,restored.position);
        result[result.length-1]^=1;
        try{BackupCodec.open(result,pass);fail("Backup adulterado aceito");}catch(java.security.GeneralSecurityException expected){}
        finally{java.util.Arrays.fill(pass,'\0');}
    }
    private boolean containsText(android.view.View v,String expected){
        if(v instanceof android.widget.TextView&&((android.widget.TextView)v).getText().toString().contains(expected))return true;
        if(v instanceof android.view.ViewGroup){android.view.ViewGroup group=(android.view.ViewGroup)v;for(int i=0;i<group.getChildCount();i++)if(containsText(group.getChildAt(i),expected))return true;}
        return false;
    }
    @Test public void epgDisplayAndEncryptedCache() throws Exception {
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        SecureLibrary store=new SecureLibrary(ctx);
        java.util.List<LibraryCore.Entry> before=store.read();GuideCore.Guide previous=store.readGuide();
        long now=System.currentTimeMillis();
        java.text.SimpleDateFormat clock=new java.text.SimpleDateFormat("yyyyMMddHHmmss Z",java.util.Locale.US);clock.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        String start=clock.format(new java.util.Date(now-3600000)),stop=clock.format(new java.util.Date(now+3600000)),end=clock.format(new java.util.Date(now+7200000));
        String xml="<tv><channel id='qa-id'><display-name>Canal QA</display-name></channel>"
            +"<programme channel='qa-id' start='"+start+"' stop='"+stop+"'><title>Programa Sintético Agora</title></programme>"
            +"<programme channel='qa-id' start='"+stop+"' stop='"+end+"'><title>Programa Sintético Depois</title></programme></tv>";
        GuideCore.Guide guide=GuideCore.parse(new java.io.ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        LibraryCore.Entry entry=new LibraryCore.Entry("Canal QA","https://example.test/fixture","Teste","TV ao vivo","auto","qa","qa-id");
        try{
            store.write(java.util.Collections.singletonList(entry));store.writeGuide(guide);
            assertEquals("qa-id",store.read().get(0).tvgId);
            assertEquals("Programa Sintético Agora",store.readGuide().now(entry,now).title);
            try(java.io.FileInputStream input=new java.io.FileInputStream(new java.io.File(ctx.getFilesDir(),"guide.v1.enc"))){
                byte[] bytes=new byte[4096];int n=input.read(bytes);assertTrue(n>29);
                assertFalse(new String(bytes,0,n,java.nio.charset.StandardCharsets.UTF_8).contains("Programa Sintético"));
            }
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
                scenario.onActivity(activity->{android.view.View root=activity.getWindow().getDecorView();assertNull(button(root,"TV ao vivo"));assertNull(button(root,"Agenda"));assertFalse(containsText(root,"Programa Sintético Agora"));assertFalse(containsText(root,"Canal QA"));});
            }
            assertEquals("Programa Sintético Agora",store.readGuide().now(entry,now).title);
        }finally{store.write(before);store.writeGuide(previous);}
    }
    @Test public void mobilePipPlaysAndTvDoesNotExposeIt(){
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            AtomicBoolean available=new AtomicBoolean(false);
            scenario.onActivity(a->{
                boolean tv=(a.getResources().getConfiguration().uiMode&android.content.res.Configuration.UI_MODE_TYPE_MASK)==android.content.res.Configuration.UI_MODE_TYPE_TELEVISION;
                boolean supported=!tv&&android.os.Build.VERSION.SDK_INT>=26&&a.getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE);
                assertEquals(supported,button(a.getWindow().getDecorView(),"Janela flutuante")!=null);available.set(supported);
                if(tv){assertFalse(supported);System.out.println("PIP_DISABLED_ON_TV");}
                else{assertTrue("Imagem Android sem PiP disponível",supported);a.startQa(0);a.qaRepeat();}
            });
            if(!available.get())return;
            AtomicBoolean ready=new AtomicBoolean(false);long deadline=SystemClock.elapsedRealtime()+20000;
            while(!ready.get()&&SystemClock.elapsedRealtime()<deadline){scenario.onActivity(a->ready.set(a.qaHasFrame()));SystemClock.sleep(80);}
            assertTrue("Vídeo não iniciou",ready.get());
            scenario.onActivity(a->button(a.getWindow().getDecorView(),"Janela flutuante").performClick());
            AtomicBoolean entered=new AtomicBoolean(false);java.util.concurrent.atomic.AtomicLong position=new java.util.concurrent.atomic.AtomicLong(-1);
            deadline=SystemClock.elapsedRealtime()+8000;
            while(!entered.get()&&SystemClock.elapsedRealtime()<deadline){
                scenario.onActivity(a->{if(a.isInPictureInPictureMode()){entered.set(true);position.set(a.qaPosition());}});SystemClock.sleep(100);
            }
            assertTrue("Sistema não entrou em PiP",entered.get());
            AtomicBoolean playing=new AtomicBoolean(false),hidden=new AtomicBoolean(false);
            deadline=SystemClock.elapsedRealtime()+8000;
            while(SystemClock.elapsedRealtime()<deadline&&!(playing.get()&&hidden.get())){
                scenario.onActivity(a->{playing.set(a.isInPictureInPictureMode()&&a.qaPosition()!=position.get()&&a.qaPosition()>=0);hidden.set(a.isInPictureInPictureMode()&&!button(a.getWindow().getDecorView(),"Filmes").isShown());});SystemClock.sleep(100);
            }
            assertTrue("Reprodução parou em PiP",playing.get());assertTrue("Navegação permaneceu visível em PiP",hidden.get());
            System.out.println("PIP_ENTRY_AND_PLAYBACK_PASS");
        }
    }
    @Test public void restrictedProfileIsolationOnAndroid() throws Exception {
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        SecureLibrary owner=new SecureLibrary(ctx);ProfileCore.State previous=owner.readProfiles();
        java.util.List<LibraryCore.Entry> original=owner.read();
        char[] pin="629405".toCharArray();ProfileCore.State state=ProfileCore.setPin(ProfileCore.initial(),pin,false);
        state=ProfileCore.add(state,"Perfil QA restrito",true,true);String child=state.profiles.get(1).id;
        ProfileCore.State selected=ProfileCore.activate(state,child,false);SecureLibrary childStore=new SecureLibrary(ctx,child);
        LibraryCore.Entry approved=new LibraryCore.Entry("Filme aprovado QA","https://example.test/approved","","Filmes","auto","qa");
        LibraryCore.Entry privateSource=new LibraryCore.Entry("Filme privado QA","https://example.test/private","","Filmes","auto","qa");privateSource.favorite=true;
        try {
            owner.write(java.util.Arrays.asList(approved,privateSource));childStore.write(java.util.Collections.singletonList(approved));owner.writeProfiles(selected);
            assertTrue(owner.readProfiles().restricted());assertFalse(ProfileCore.mayManageSources(owner.readProfiles()));
            assertEquals(2,owner.read().size());assertEquals(1,childStore.read().size());assertFalse(childStore.read().get(0).favorite);
            ProfileCore.Auth auth=ProfileCore.authenticate(owner.readProfiles(),pin,System.currentTimeMillis());assertTrue(auth.allowed);
            try{ProfileCore.activate(owner.readProfiles(),ProfileCore.OWNER,false);fail("Troca sem PIN aceita");}catch(SecurityException expected){}
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
                scenario.onActivity(a->{android.view.View root=a.getWindow().getDecorView();assertTrue(containsText(root,"Perfil QA restrito"));
                    button(root,"Filmes").performClick();assertTrue(containsText(root,"Filme aprovado QA"));assertFalse(containsText(root,"Filme privado QA"));
                    assertNull(button(root,"Guia EPG"));
                });
            }
        }finally{
            java.util.Arrays.fill(pin,'\0');owner.write(original);owner.writeProfiles(previous);
            new java.io.File(ctx.getFilesDir(),"profile-"+child+"-library.v1.enc").delete();
        }
    }
    @Test public void radioAudioOnlyControls(){
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->a.startQaRadio());AtomicBoolean ready=new AtomicBoolean(false);long deadline=SystemClock.elapsedRealtime()+20000;
            while(!ready.get()&&SystemClock.elapsedRealtime()<deadline){scenario.onActivity(a->ready.set(a.qaAudioPlaying()));SystemClock.sleep(100);}
            assertTrue("Áudio WAV não avançou no player",ready.get());
            scenario.onActivity(a->{android.view.View root=a.getWindow().getDecorView();assertTrue(containsText(root,"Reprodução de áudio"));
                assertFalse(button(root,"Tela cheia").isShown());assertFalse(button(root,"Próximo episódio").isShown());
                android.widget.Button pause=button(root,"Pausar");assertNotNull(pause);assertTrue(pause.isShown());pause.performClick();assertNotNull(button(root,"Reproduzir"));
                button(root,"Reproduzir").performClick();assertNotNull(button(root,"Pausar"));
                button(root,"Parar").performClick();assertTrue(button(root,"Filmes").isShown());
            });
        }
    }
    private boolean coverVisible(android.view.View v){
        if(v instanceof android.widget.ImageView&&"Capa personalizada".contentEquals(v.getContentDescription()==null?"":v.getContentDescription()))return v.isShown()&&((android.widget.ImageView)v).getDrawable()!=null;
        if(v instanceof android.view.ViewGroup){android.view.ViewGroup g=(android.view.ViewGroup)v;for(int i=0;i<g.getChildCount();i++)if(coverVisible(g.getChildAt(i)))return true;}return false;
    }
    @Test public void syncCodecAndMergeOnAndroid() throws Exception{
        String code=NativeSyncCodec.newCode();
        LibraryCore.Entry local=new LibraryCore.Entry("Fonte local QA","https://example.test/sync-local","QA","Filmes","file","local");
        LibraryCore.Entry remote=new LibraryCore.Entry("Fonte remota QA","https://example.test/sync-local","QA","Filmes","file","remote");remote.favorite=true;remote.position=24000;
        LibraryCore.Entry newSource=new LibraryCore.Entry("Fonte nova QA","https://example.test/sync-new","QA","Séries","auto","remote");
        try(NativeSyncCodec.Material first=NativeSyncCodec.material(code);NativeSyncCodec.Material second=NativeSyncCodec.material(code)){
            byte[] payload=NativeSyncCodec.pack(java.util.Arrays.asList(remote,newSource));NativeSyncCodec.Envelope envelope=NativeSyncCodec.seal(first,payload);
            java.util.List<LibraryCore.Entry> received=NativeSyncCodec.unpack(NativeSyncCodec.open(second,envelope));
            NativeSyncMerge.Plan localState=NativeSyncMerge.merge(java.util.Collections.singletonList(local),received,false),remoteState=NativeSyncMerge.merge(java.util.Collections.singletonList(local),received,true);
            assertEquals(1,localState.added);assertFalse(localState.rows.get(0).favorite);assertEquals(0L,localState.rows.get(0).position);
            assertEquals(1,remoteState.changed);assertTrue(remoteState.rows.get(0).favorite);assertEquals(24000L,remoteState.rows.get(0).position);assertEquals("Fonte local QA",remoteState.rows.get(0).name);
            assertFalse(local.favorite);assertNull(NativeSyncHttp.origin("http://example.test"));assertEquals("https://example.test",NativeSyncHttp.origin("https://example.test/"));
        }
    }
    @Test public void artworkEncryptedAndRendered() throws Exception {
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        SecureLibrary store=new SecureLibrary(ctx);java.util.List<LibraryCore.Entry> before=store.read();
        String seed=java.util.UUID.randomUUID().toString(),childId=seed.replace("-","");
        LibraryCore.Entry movie=new LibraryCore.Entry("Filme Capa QA","https://example.test/"+seed,"QA","Filmes","file","fixture");
        String id=ArtworkCore.entry(movie);SecureLibrary child=new SecureLibrary(ctx,childId);
        try{
            android.graphics.Bitmap original=android.graphics.Bitmap.createBitmap(1080,1620,android.graphics.Bitmap.Config.ARGB_8888);
            original.eraseColor(0xff214454);java.io.ByteArrayOutputStream png=new java.io.ByteArrayOutputStream();original.compress(android.graphics.Bitmap.CompressFormat.PNG,100,png);original.recycle();
            byte[] jpeg=PosterDecoder.normalize(new java.io.ByteArrayInputStream(png.toByteArray()));
            ArtworkCore.Record r=new ArtworkCore.Record("Sinopse exclusivamente sintética QA",jpeg);
            android.graphics.Bitmap preview=PosterDecoder.preview(r);assertNotNull(preview);assertTrue(preview.getWidth()<=640&&preview.getHeight()<=640);preview.recycle();
            try{PosterDecoder.normalize(new java.io.ByteArrayInputStream(new byte[]{1,2,3}));fail("Arquivo inválido aceito");}catch(java.io.IOException expected){}
            store.write(java.util.Collections.singletonList(movie));store.writeArtwork(id,r);
            assertEquals(r.synopsis,store.readArtwork(id).synopsis);assertTrue(child.readArtwork(id).empty());
            java.io.File ownerFile=new java.io.File(new java.io.File(ctx.getFilesDir(),"artwork-v1"),id+".enc");
            byte[] encrypted;
            try(java.io.InputStream in=new java.io.FileInputStream(ownerFile);java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
                byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);encrypted=out.toByteArray();
            }
            assertFalse(new String(encrypted,java.nio.charset.StandardCharsets.UTF_8).contains(r.synopsis));
            java.io.File childDir=new java.io.File(ctx.getFilesDir(),"profile-"+childId+"-artwork-v1");assertTrue(childDir.mkdir());
            try(java.io.OutputStream out=new java.io.FileOutputStream(new java.io.File(childDir,id+".enc"))){out.write(encrypted);}
            try{child.readArtwork(id);fail("Metadados copiados entre perfis foram aceitos");}catch(java.security.GeneralSecurityException expected){}
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
                scenario.onActivity(a->{android.view.View root=a.getWindow().getDecorView();button(root,"Filmes").performClick();
                    assertNotNull(button(root,"Filme Capa QA"));button(root,"Filme Capa QA").performClick();assertNotNull(button(root,"Editar capa e sinopse"));});
                AtomicBoolean loaded=new AtomicBoolean(false);long deadline=SystemClock.elapsedRealtime()+10000;
                while(!loaded.get()&&SystemClock.elapsedRealtime()<deadline){scenario.onActivity(a->{android.view.View root=a.getWindow().getDecorView();loaded.set(containsText(root,r.synopsis)&&coverVisible(root));});SystemClock.sleep(100);}
                assertTrue("Capa e sinopse não foram renderizadas",loaded.get());
            }
        }finally{
            store.writeArtwork(id,ArtworkCore.empty());child.writeArtwork(id,ArtworkCore.empty());new java.io.File(ctx.getFilesDir(),"profile-"+childId+"-artwork-v1").delete();store.write(before);
        }
    }
    @Test public void seriesDetailsAndMovieUI() throws Exception{
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        SecureLibrary store=new SecureLibrary(ctx);java.util.List<LibraryCore.Entry> before=store.read();
        LibraryCore.Entry a=new LibraryCore.Entry("Série Sintética S01E01","https://example.test/episode1","QA","Séries","auto","fixture"),
            b=new LibraryCore.Entry("Série Sintética 1x02","https://example.test/episode2","QA","Séries","auto","fixture"),
            c=new LibraryCore.Entry("Série Sintética S02E01","https://example.test/episode3","QA","Séries","auto","fixture"),
            film=new LibraryCore.Entry("Filme Sintético","https://example.test/movie","QA","Filmes","auto","fixture");
        film.position=120000;
        try{
            store.write(java.util.Arrays.asList(a,b,c,film));
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
                scenario.onActivity(activity->{
                    android.view.View root=activity.getWindow().getDecorView();
                    button(root,"Séries").performClick();android.widget.Button series=button(root,"Série Sintética\n2 temp. · 3 ep.");
                    assertNotNull("Série agrupada não encontrada",series);series.performClick();
                    assertNotNull(button(root,"Temporada 1"));assertNotNull(button(root,"Temporada 2"));
                    button(root,"Temporada 2").performClick();assertNotNull(button(root,"Série Sintética S02E01"));assertNull(button(root,"Série Sintética S01E01"));
                    button(root,"Série Sintética S02E01").performClick();assertNotNull(button(root,"Assistir"));
                    assertNotNull(button(root,"Temporadas e episódios"));activity.onBackPressed();assertNotNull(button(root,"Temporada 2"));
                    activity.onBackPressed();assertNotNull(button(root,"Série Sintética\n2 temp. · 3 ep."));
                    button(root,"Filmes").performClick();button(root,"Filme Sintético").performClick();assertNotNull(button(root,"Continuar assistindo"));assertNotNull(button(root,"Recomeçar"));
                    assertNotNull(button(root,"☆ Favoritar"));button(root,"☆ Favoritar").performClick();assertNotNull(button(root,"★ Remover dos favoritos"));
                    activity.onBackPressed();assertNotNull(button(root,"Filme Sintético"));
                });
            }
            assertTrue(store.read().get(3).favorite);
        }finally{store.write(before);}
    }
    @Test public void largePlaylistReadOnAndroid() throws Exception {
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        java.io.File f=java.io.File.createTempFile("ultra-qa-",".m3u",ctx.getCacheDir());
        try{
            SecureLibrary library=new SecureLibrary(ctx);java.util.List<LibraryCore.Entry> before=library.read();
            String m3u="#EXTM3U\n#EXT-X-SESSION-DATA:DATA-ID=\"qa\",VALUE=\"fixture\"\n#EXTINF:-1 tvg-id=\"qa\" group-title=\"TV ao vivo\",Notícias Sintéticas\nhttps://example.test/qa-one.m3u8\n#EXTINF:-1 group-title=\"TV ao vivo\",Notícias HTTP\nhttp://example.test/qa-two.m3u8\n";
            try(java.io.OutputStream out=new java.io.FileOutputStream(f)){out.write(m3u.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
            LargePlaylistCore.Result r;
            try(java.io.InputStream in=ctx.getContentResolver().openInputStream(android.net.Uri.fromFile(f))){r=LargePlaylistCore.scan(in,"TV ao vivo","noticias",false,1000,java.util.Collections.emptyList());}
            assertEquals(2,r.total);assertEquals(1,r.http);assertEquals(1,r.https);assertEquals(1,r.rows.size());assertTrue(LibraryCore.permitted(r.rows.get(0).url,false));
            java.util.List<LibraryCore.Entry> after=library.read();assertEquals(before.size(),after.size());
            for(int k=0;k<before.size();k++)assertEquals(before.get(k).url,after.get(k).url);
        }finally{f.delete();}
    }
    @Test public void multiviewConcurrentSynthetic(){
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        android.content.Intent intent=new android.content.Intent(ctx,MultiViewActivity.class)
            .putExtra("synthetic",true)
            .putExtra(MultiViewActivity.URL[0],"asset:///media/qa.mp4")
            .putExtra(MultiViewActivity.URL[1],"asset:///media/hls/master.m3u8")
            .putExtra(MultiViewActivity.NAME[0],"Laboratório A")
            .putExtra(MultiViewActivity.NAME[1],"Laboratório B")
            .putExtra(MultiViewActivity.FORMAT[0],"file")
            .putExtra(MultiViewActivity.FORMAT[1],"hls");
        try(ActivityScenario<MultiViewActivity> scenario=ActivityScenario.launch(intent)){
            AtomicBoolean pass=new AtomicBoolean(false);
            long deadline=SystemClock.elapsedRealtime()+25000;
            while(SystemClock.elapsedRealtime()<deadline&&!pass.get()){
                scenario.onActivity(a->pass.set(a.qaBothPlaying()));SystemClock.sleep(200);
            }
            assertTrue("Duas transmissões não renderizaram e avançaram simultaneamente",pass.get());
            scenario.onActivity(a->{
                assertTrue(a.qaOneAudioAtMost());
                android.widget.Button soundB=button(a.getWindow().getDecorView(),"Som B");
                assertNotNull(soundB);soundB.performClick();
                assertTrue(soundB.isSelected());assertTrue(a.qaOneAudioAtMost());
            });
        }
    }
    private int countButtons(android.view.View v,String label){
        int n=v instanceof android.widget.Button&&label.contentEquals(((android.widget.Button)v).getText())?1:0;
        if(v instanceof android.view.ViewGroup){android.view.ViewGroup g=(android.view.ViewGroup)v;for(int i=0;i<g.getChildCount();i++)n+=countButtons(g.getChildAt(i),label);}
        return n;
    }
    @Test public void reconnectKeepsVodPositionAndDecodesAgain(){
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->{a.startQa(0);a.qaRepeat();});
            java.util.concurrent.atomic.AtomicLong before=new java.util.concurrent.atomic.AtomicLong(-1);
            long limit=SystemClock.elapsedRealtime()+25000;
            while(SystemClock.elapsedRealtime()<limit&&before.get()<0){
                scenario.onActivity(a->{long p=a.qaPosition();if(a.qaHasFrame()&&p>=900&&p<3500)before.set(p);});SystemClock.sleep(100);
            }
            assertTrue("Vídeo sintético não avançou antes de reconectar",before.get()>=900);
            scenario.onActivity(a->{
                long p=a.qaPosition();assertTrue(p>=0);
                button(a.getWindow().getDecorView(),"Reconectar").performClick();
                assertEquals(1,a.qaRecoveryCount());assertTrue("Reconexão não preservou posição do vídeo",a.qaPosition()>=Math.max(0,p-400));
            });
            AtomicBoolean decoded=new AtomicBoolean(false),error=new AtomicBoolean(false);
            limit=SystemClock.elapsedRealtime()+25000;
            while(SystemClock.elapsedRealtime()<limit&&!decoded.get()&&!error.get()){
                scenario.onActivity(a->{decoded.set(a.qaHasFrame()&&a.qaPosition()>before.get()+150);error.set(a.qaHasError());});SystemClock.sleep(100);
            }
            assertFalse("Player sinalizou erro após reconexão",error.get());assertTrue("Vídeo não voltou a decodificar",decoded.get());
        }
    }
    @Test public void duplicateChannelsGroupedWithoutDeletingSources() throws Exception{
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        SecureLibrary store=new SecureLibrary(ctx);java.util.List<LibraryCore.Entry> before=store.read();
        LibraryCore.Entry a=new LibraryCore.Entry("Canal QA Agrupado","https://example.test/a","QA","TV ao vivo","hls","qa-group","qa-id");
        LibraryCore.Entry b=new LibraryCore.Entry("Canal QA Agrupado","https://example.test/b","QA","TV ao vivo","hls","qa-group","qa-id");b.favorite=true;
        try{store.write(java.util.Arrays.asList(a,b));
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
                scenario.onActivity(activity->{android.view.View root=activity.getWindow().getDecorView();assertFalse(containsText(root,"Canal QA Agrupado"));button(root,"Favoritos").performClick();assertFalse(containsText(root,"Canal QA Agrupado"));button(root,"Busca geral").performClick();assertFalse(containsText(root,"Canal QA Agrupado"));});
            }
            assertEquals(2,store.read().size());assertTrue(store.read().get(1).favorite);
        }finally{store.write(before);}
    }
    @Test public void consolidatedPlayerOptions(){
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->{a.startQa(0);android.view.View root=a.getWindow().getDecorView();assertNotNull(button(root,"Ajustes do player"));assertNull(button(root,"Ultra Audio"));assertNull(button(root,"Ultra Network"));assertNull(button(root,"−10 s"));button(root,"Ajustes do player").performClick();});
            assertTrue("Ajustes unificados não foram exibidos",awaitDialogLabels("Ajustes do player","Velocidade","Qualidade","Legendas"));
            clickActiveDialog("Fechar");
        }
    }
    @Test public void playbackModeAndDiagnostics(){
        android.content.Context context=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        PlaybackPolicy.Mode previous=PlaybackTuning.mode(context);
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->{a.qaSetPlaybackMode("ECONOMY");a.startQa(1);assertEquals(480,a.qaVideoLimit());assertEquals(1200000,a.qaBitrateLimit());});
            AtomicBoolean pass=new AtomicBoolean(false);long deadline=SystemClock.elapsedRealtime()+25000;
            while(!pass.get()&&SystemClock.elapsedRealtime()<deadline){
                scenario.onActivity(a->pass.set(a.qaHasFrame()&&!a.qaHasError()));SystemClock.sleep(150);
            }
            assertTrue("Economia de dados não reproduziu HLS",pass.get());
            scenario.onActivity(a->{
                assertEquals(PlaybackPolicy.Mode.ECONOMY,PlaybackTuning.mode(a));
                android.widget.Button diag=button(a.getWindow().getDecorView(),"Diagnóstico");assertNotNull(diag);assertTrue(diag.isShown());
                diag.performClick();
            });
            assertTrue("O diagnóstico não apareceu",awaitDialogLabels("Diagnóstico de reprodução"));
            clickActiveDialog("Fechar");
            SystemClock.sleep(300);
            scenario.onActivity(a->{assertEquals(480,a.qaVideoLimit());assertFalse(a.qaHasError());});
        }finally{PlaybackTuning.save(context,previous);}
    }
    @Test public void mobileResponsiveVodLandscapeAndOpenCatalog(){
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            AtomicBoolean tv=new AtomicBoolean(false),portrait=new AtomicBoolean(false),ready=new AtomicBoolean(false),restored=new AtomicBoolean(false);
            scenario.onActivity(a->{
                android.view.View root=a.getWindow().getDecorView();
                tv.set((a.getResources().getConfiguration().uiMode&android.content.res.Configuration.UI_MODE_TYPE_MASK)==android.content.res.Configuration.UI_MODE_TYPE_TELEVISION);
                button(root,"Filmes").performClick();assertNotNull(button(root,"Spring"));assertNotNull(button(root,"Elephants Dream"));
                assertTrue(containsText(root,"3 títulos"));assertTrue(containsText(root,"Filmes"));assertNotNull(button(root,"Spring").getCompoundDrawables()[1]);
                button(root,"Séries").performClick();android.widget.Button cam=button(root,"Caminandes\n1 temp. · 2 ep.");assertNotNull(cam);assertTrue(cam.getContentDescription().toString().contains("Caminandes • catálogo aberto"));
                if(!tv.get())a.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            });
            if(!tv.get()){
                long end=SystemClock.elapsedRealtime()+10000;
                while(SystemClock.elapsedRealtime()<end&&!portrait.get()){scenario.onActivity(a->portrait.set(a.getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_PORTRAIT));SystemClock.sleep(150);}
                assertTrue("portrait browsing",portrait.get());
            }
            scenario.onActivity(a->{a.startQaLandscape();a.qaRepeat();});
            long end=SystemClock.elapsedRealtime()+25000;
            while(SystemClock.elapsedRealtime()<end&&!ready.get()){
                scenario.onActivity(a->ready.set(a.qaHasFrame()&&a.qaVideoFits()&&(tv.get()||a.qaLandscapeMode()&&!button(a.getWindow().getDecorView(),"Filmes").isShown()&&a.getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE)));
                SystemClock.sleep(200);
            }
            assertTrue("landscape decoder, video bounds and navigation",ready.get());
            scenario.onActivity(a->a.onBackPressed());
            end=SystemClock.elapsedRealtime()+10000;
            while(SystemClock.elapsedRealtime()<end&&!restored.get()){
                scenario.onActivity(a->restored.set(button(a.getWindow().getDecorView(),"Filmes").isShown()&&!a.qaLandscapeMode()&&(tv.get()||a.getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_PORTRAIT)));
                SystemClock.sleep(150);
            }
            assertTrue("navigation and orientation restored",restored.get());
        }
    }
    private boolean tv(MainActivity a){return (a.getResources().getConfiguration().uiMode&android.content.res.Configuration.UI_MODE_TYPE_MASK)==android.content.res.Configuration.UI_MODE_TYPE_TELEVISION;}
    private boolean shownText(android.view.View view,String value){
        if(view instanceof android.widget.TextView&&view.isShown()&&value.contentEquals(((android.widget.TextView)view).getText()))return true;
        if(view instanceof android.view.ViewGroup){android.view.ViewGroup group=(android.view.ViewGroup)view;for(int i=0;i<group.getChildCount();i++)if(shownText(group.getChildAt(i),value))return true;}
        return false;
    }
    private void focusIfTv(MainActivity a,android.widget.Button b){assertNotNull(b);if(tv(a))assertTrue(b.requestFocus());}
    private void focusedIfTv(MainActivity a,android.widget.Button b){assertNotNull(b);if(tv(a))assertTrue("Foco deveria estar em "+b.getText(),b.isFocused());}
    @Test public void onDemandHomeHidesLiveEverywhereAndPreservesRecords() throws Exception{
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        SecureLibrary store=new SecureLibrary(ctx);java.util.List<LibraryCore.Entry> before=store.read();
        LibraryCore.Entry hidden=new LibraryCore.Entry("Canal de QA","https://example.test/live","QA","TV ao vivo","hls","fixture");hidden.favorite=true;hidden.position=2000;
        LibraryCore.Entry sports=new LibraryCore.Entry("Canal de Esportes QA","https://example.test/sport","QA","Esportes","hls","fixture","sport-id");sports.favorite=true;
        try{
            store.write(java.util.Arrays.asList(hidden,sports));
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
                scenario.onActivity(a->{
                    android.view.View root=a.getWindow().getDecorView();assertTrue(button(root,"Início").isSelected());assertTrue(a.qaCatalogOnly());assertFalse(findEdit(root).isShown());assertNull(button(root,"TV ao vivo"));assertNull(button(root,"Agenda"));assertNull(button(root,"Carregar lista oficial • Brasil"));
                    assertNull(button(root,"Esportes"));assertFalse(containsText(root,"Canal de Esportes QA"));button(root,"Doramas").performClick();assertFalse(containsText(root,"Canal de Esportes QA"));
                    button(root,"Favoritos").performClick();assertFalse(containsText(root,"Canal de QA"));assertFalse(containsText(root,"Canal de Esportes QA"));
                    button(root,"Início").performClick();assertFalse(containsText(root,"Canal de QA"));
                    button(root,"Busca geral").performClick();assertFalse(containsText(root,"Canal de QA"));assertFalse(containsText(root,"Canal de Esportes QA"));
                });
            }
            assertEquals(2,store.read().size());assertTrue(store.read().get(0).favorite);
        }finally{store.write(before);}
    }
    private android.widget.EditText findEdit(android.view.View v){
        if(v instanceof android.widget.EditText)return (android.widget.EditText)v;
        if(v instanceof android.view.ViewGroup){android.view.ViewGroup g=(android.view.ViewGroup)v;for(int i=0;i<g.getChildCount();i++){android.widget.EditText e=findEdit(g.getChildAt(i));if(e!=null)return e;}}
        return null;
    }
    @Test public void homeShelvesAndFavoritesRespectProfileHistory() throws Exception{
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        SecureLibrary store=new SecureLibrary(ctx);java.util.List<LibraryCore.Entry> before=store.read();
        LibraryCore.Entry resume=new LibraryCore.Entry("QA Retomar","https://example.test/resume","QA","Filmes","file","home");
        LibraryCore.Entry recent=new LibraryCore.Entry("QA Recente","https://example.test/recent","QA","Séries","file","home");
        LibraryCore.Entry suggested=new LibraryCore.Entry("QA Sugestão","https://example.test/suggestion","QA","Filmes","file","home");
        LibraryCore.Entry radio=new LibraryCore.Entry("QA Oculto Rádio","https://example.test/radio","QA","Rádios","file","home");
        resume.position=120000;resume.lastDuration=600000;resume.lastPlayed=3000;recent.lastPlayed=2000;suggested.favorite=true;radio.favorite=true;radio.position=15000;radio.lastPlayed=4000;
        try{
            store.write(java.util.Arrays.asList(resume,recent,suggested,radio));
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
                scenario.onActivity(a->{
                    android.view.View root=a.getWindow().getDecorView();
                    assertTrue(a.qaCatalogOnly());assertTrue(button(root,"Início").isSelected());
                    assertTrue(containsText(root,"Continuar assistindo"));assertTrue(containsText(root,"QA Retomar"));assertTrue(containsText(root,"Sugestões para você"));assertNotNull(button(root,"QA Sugestão"));assertTrue(containsText(root,"Assistidos recentemente"));assertNotNull(button(root,"QA Recente"));
                    assertNull(button(root,"Rádios"));assertFalse(containsText(root,"QA Oculto Rádio"));
                    button(root,"Favoritos").performClick();assertTrue(button(root,"Favoritos").isSelected());assertNotNull(button(root,"QA Sugestão"));assertFalse(containsText(root,"QA Oculto Rádio"));
                    button(root,"Busca geral").performClick();assertFalse(containsText(root,"QA Oculto Rádio"));
                    button(root,"Início").performClick();button(root,"QA Retomar\nRetomar de 2 min").performClick();assertTrue(a.qaCatalogOnly());assertNotNull(button(root,"Continuar assistindo"));a.onBackPressed();assertTrue(button(root,"Início").isSelected());
                });
            }
            assertEquals(4,store.read().size());assertTrue(store.read().get(3).favorite);
        }finally{store.write(before);}
    }
    @Test public void doramasAreIndependentAndSportsNeverSurface() throws Exception{
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        SecureLibrary store=new SecureLibrary(ctx);java.util.List<LibraryCore.Entry> before=store.read();
        LibraryCore.Entry first=new LibraryCore.Entry("QA Dorama S01E01","https://example.test/dorama-one","Coleção","Doramas","file","separate");
        LibraryCore.Entry second=new LibraryCore.Entry("QA Dorama S01E02","https://example.test/dorama-two","Coleção","Doramas","file","separate");
        LibraryCore.Entry sibling=new LibraryCore.Entry("QA Dorama S01E01","https://example.test/series-one","Coleção","Séries","file","separate");
        LibraryCore.Entry sport=new LibraryCore.Entry("Partida Gravada QA","https://example.test/sport-recorded","QA","Esportes","file","separate");
        sport.favorite=true;sport.position=120000;sport.lastDuration=300000;sport.lastPlayed=5000;
        first.position=240000;first.lastDuration=600000;first.lastPlayed=4000;
        try{
            store.write(java.util.Arrays.asList(first,second,sibling,sport));
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
                scenario.onActivity(a->{
                    android.view.View root=a.getWindow().getDecorView();assertTrue(a.qaCatalogOnly());assertNotNull(button(root,"Detalhes"));assertNull(button(root,"Esportes"));assertFalse(containsText(root,"Partida Gravada QA"));
                    button(root,"Doramas").performClick();android.widget.Button poster=button(root,"QA Dorama\n1 temp. · 2 ep.");focusIfTv(a,poster);poster.performClick();
                    assertNotNull(button(root,"QA Dorama S01E01"));assertNotNull(button(root,"QA Dorama S01E02"));assertTrue(a.qaCatalogOnly());
                    a.onBackPressed();assertTrue(button(root,"Doramas").isSelected());
                    button(root,"Séries").performClick();assertNotNull(button(root,"QA Dorama\n1 temp. · 1 ep."));assertNull(button(root,"QA Dorama\n1 temp. · 2 ep."));
                    button(root,"Favoritos").performClick();assertFalse(containsText(root,"Partida Gravada QA"));
                    button(root,"Busca geral").performClick();assertFalse(containsText(root,"Partida Gravada QA"));
                    button(root,"Início").performClick();assertFalse(containsText(root,"Partida Gravada QA"));
                });
            }
            assertEquals(4,store.read().size());assertEquals(600000L,store.read().get(0).lastDuration);assertTrue(store.read().get(3).favorite);
        }finally{store.write(before);}
    }
    @Test public void catalogFocusReturnsToPosterEpisodeAndFavorite() throws Exception{
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        SecureLibrary store=new SecureLibrary(ctx);java.util.List<LibraryCore.Entry> before=store.read();
        LibraryCore.Entry one=new LibraryCore.Entry("Série Navegação S01E01","https://example.test/nav1","QA","Séries","file","focus"),
            two=new LibraryCore.Entry("Série Navegação S02E01","https://example.test/nav2","QA","Séries","file","focus"),
            film=new LibraryCore.Entry("Cinema Navegação","https://example.test/navfilm","QA","Filmes","file","focus");
        try{
            store.write(java.util.Arrays.asList(one,two,film));
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
                scenario.onActivity(a->{
                    android.view.View root=a.getWindow().getDecorView();button(root,"Filmes").performClick();
                    android.widget.Button poster=button(root,"Cinema Navegação");focusIfTv(a,poster);poster.performClick();
                    focusedIfTv(a,button(root,"Assistir"));
                    android.widget.Button star=button(root,"☆ Favoritar");focusIfTv(a,star);star.performClick();
                    focusedIfTv(a,button(root,"★ Remover dos favoritos"));a.onBackPressed();focusedIfTv(a,button(root,"Cinema Navegação"));
                    button(root,"Séries").performClick();android.widget.Button series=button(root,"Série Navegação\n2 temp. · 2 ep.");focusIfTv(a,series);series.performClick();
                    android.widget.Button season=button(root,"Temporada 2");focusIfTv(a,season);season.performClick();focusedIfTv(a,button(root,"Temporada 2"));
                    android.widget.Button episode=button(root,"Série Navegação S02E01");focusIfTv(a,episode);episode.performClick();focusedIfTv(a,button(root,"Assistir"));
                    a.onBackPressed();focusedIfTv(a,button(root,"Série Navegação S02E01"));assertTrue(button(root,"Temporada 2").isSelected());
                    a.onBackPressed();focusedIfTv(a,button(root,"Série Navegação\n2 temp. · 2 ep."));
                });
            }
        }finally{store.write(before);}
    }
    private void awaitRemoteState(ActivityScenario<MainActivity> scenario,boolean present,boolean playing){
        AtomicBoolean matched=new AtomicBoolean(false);long end=SystemClock.elapsedRealtime()+5000;
        while(SystemClock.elapsedRealtime()<end&&!matched.get()){
            scenario.onActivity(a->matched.set(a.qaPlayerPresent()==present&&(!present||a.qaPlayWhenReady()==playing)));
            if(!matched.get())SystemClock.sleep(100);
        }
        assertTrue("Comando de mídia não alterou o estado esperado",matched.get());
    }
    @Test public void mediaKeysPauseResumeAndStopSyntheticPlayback(){
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            AtomicBoolean tvMode=new AtomicBoolean(false),ready=new AtomicBoolean(false);
            scenario.onActivity(a->{tvMode.set(tv(a));a.startQa(0);a.qaRepeat();});
            long limit=SystemClock.elapsedRealtime()+25000;
            while(SystemClock.elapsedRealtime()<limit&&!ready.get()){scenario.onActivity(a->ready.set(a.qaHasFrame()));SystemClock.sleep(100);}
            assertTrue("Mídia local não decodificou",ready.get());
            if(tvMode.get()){
                android.app.Instrumentation ins=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation();
                // Send real Android key events while a player action, not the video, holds focus.
                scenario.onActivity(a->{android.widget.Button action=button(a.getWindow().getDecorView(),"Diagnóstico");assertNotNull(action);assertTrue(action.requestFocus());});
                ins.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE);
                awaitRemoteState(scenario,true,false);
                ins.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_MEDIA_PLAY);
                awaitRemoteState(scenario,true,true);
                ins.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
                awaitRemoteState(scenario,true,false);
                ins.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
                awaitRemoteState(scenario,true,true);
                ins.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_MEDIA_STOP);
                awaitRemoteState(scenario,false,false);
            }else scenario.onActivity(a->{button(a.getWindow().getDecorView(),"Parar").performClick();assertFalse(a.qaPlayerPresent());});
        }
    }
    /** Local-only HTTP fixture serves the original synthetic film, never a third-party stream. */
    private static final class LocalClip implements AutoCloseable {
        final java.net.ServerSocket server;
        final Thread thread;
        final java.util.concurrent.atomic.AtomicInteger requests=new java.util.concurrent.atomic.AtomicInteger();
        final java.util.Set<String> paths=java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<String,Boolean>());
        final byte[] data;
        LocalClip(android.content.Context ctx)throws Exception{
            try(java.io.InputStream in=ctx.getAssets().open("media/qa.mp4");java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
                byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){out.write(buf,0,n);if(out.size()>2000000)throw new java.io.IOException("Fixture too large");}data=out.toByteArray();
            }
            server=new java.net.ServerSocket(0,8,java.net.InetAddress.getByName("127.0.0.1"));
            thread=new Thread(()->{
                while(!server.isClosed()){
                    try(java.net.Socket sock=server.accept()){
                        sock.setSoTimeout(3000);
                        java.io.BufferedReader reader=new java.io.BufferedReader(new java.io.InputStreamReader(sock.getInputStream(),java.nio.charset.StandardCharsets.US_ASCII));
                        String line=reader.readLine();if(line==null)continue;String[] request=line.split(" ");if(request.length>1)paths.add(request[1]);boolean head=line.startsWith("HEAD ");int first=0,last=data.length-1;boolean partial=false;
                        for(int k=0;k<80;k++){
                            line=reader.readLine();if(line==null||line.isEmpty())break;
                            if(line.toLowerCase(java.util.Locale.ROOT).startsWith("range: bytes=")){
                                String[] range=line.substring(13).trim().split("-",2);
                                if(range.length==2&&!range[0].isEmpty()){first=Integer.parseInt(range[0]);if(!range[1].isEmpty())last=Math.min(last,Integer.parseInt(range[1]));partial=true;}
                            }
                        }
                        if(first<0||first>last||last>=data.length)continue;
                        requests.incrementAndGet();
                        java.io.OutputStream out=sock.getOutputStream();
                        String h="HTTP/1.1 "+(partial?"206 Partial Content":"200 OK")+"\r\nContent-Type: video/mp4\r\nAccept-Ranges: bytes\r\nContent-Length: "+(last-first+1)+"\r\nConnection: close\r\n";
                        if(partial)h+="Content-Range: bytes "+first+"-"+last+"/"+data.length+"\r\n";
                        out.write((h+"\r\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));if(!head)out.write(data,first,last-first+1);out.flush();
                    }catch(Exception e){if(server.isClosed())break;}
                }
            },"ultratv-loopback-qa");
            thread.setDaemon(true);thread.start();
        }
        String url(String name){return "http://127.0.0.1:"+server.getLocalPort()+"/"+name+".mp4";}
        @Override public void close()throws Exception{server.close();thread.join(3500);}
    }
    private boolean dialogLabel(android.view.View v,String label){
        if(!v.isShown())return false;
        if(v instanceof android.widget.TextView&&((android.widget.TextView)v).getText().toString().contains(label))return true;
        if(v instanceof android.widget.ListView){android.widget.ListAdapter adapter=((android.widget.ListView)v).getAdapter();if(adapter!=null){for(int i=0;i<Math.min(adapter.getCount(),100);i++){Object item=adapter.getItem(i);if(item!=null&&label.equals(item.toString()))return true;}}}
        if(v instanceof android.view.ViewGroup){android.view.ViewGroup group=(android.view.ViewGroup)v;for(int i=0;i<group.getChildCount();i++)if(dialogLabel(group.getChildAt(i),label))return true;}
        return false;
    }
    private boolean awaitDialogLabels(String... labels){
        android.app.Instrumentation ins=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation();long end=SystemClock.elapsedRealtime()+8000;AtomicBoolean found=new AtomicBoolean(false);
        while(SystemClock.elapsedRealtime()<end&&!found.get()){
            ins.runOnMainSync(()->{for(android.view.View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){
                if(!root.isAttachedToWindow()||!root.isShown()||root.getWindowVisibility()!=android.view.View.VISIBLE)continue;
                android.widget.Button close=button(root,"Fechar");if(close==null||!close.isShown())continue;
                boolean all=true;for(String label:labels)if(!dialogLabel(root,label)){all=false;break;}if(all){found.set(true);return;}
            }});if(!found.get())SystemClock.sleep(100);
        }return found.get();
    }
    private void clickActiveDialog(String label){
        // Inspect actual app windows on the main thread; the emulator's accessibility
        // active window may be a system overlay even when the real dialog is visible.
        android.app.Instrumentation ins=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation();long deadline=SystemClock.elapsedRealtime()+8000;
        AtomicBoolean clicked=new AtomicBoolean(false);
        while(SystemClock.elapsedRealtime()<deadline&&!clicked.get()){
            ins.runOnMainSync(()->{for(android.view.View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){
                if(!root.isAttachedToWindow()||!root.isShown()||root.getWindowVisibility()!=android.view.View.VISIBLE)continue;
                android.widget.Button b=button(root,label);
                if(b!=null&&b.isShown()&&b.isEnabled()&&b.performClick()){clicked.set(true);return;}
            }});
            if(!clicked.get())SystemClock.sleep(100);
        }
        assertTrue("Ação de diálogo indisponível: "+label,clicked.get());SystemClock.sleep(200);
    }
    private void awaitLocalFrame(ActivityScenario<MainActivity> scenario){
        AtomicBoolean frame=new AtomicBoolean(false),error=new AtomicBoolean(false);long end=SystemClock.elapsedRealtime()+25000;
        while(SystemClock.elapsedRealtime()<end&&!frame.get()&&!error.get()){
            scenario.onActivity(a->{frame.set(a.qaHasFrame());error.set(a.qaHasError());});SystemClock.sleep(100);
        }
        assertFalse("Fonte sintética local reportou erro",error.get());assertTrue("Fonte sintética local não decodificou",frame.get());
    }
    private void captureSelectionQa(android.content.Context ctx,String name){
        try{
            android.graphics.Bitmap screenshot=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
            if(screenshot!=null){
                try{
                    java.io.File dir=ctx.getExternalFilesDir(null);
                    if(dir!=null)try(java.io.FileOutputStream out=new java.io.FileOutputStream(new java.io.File(dir,name+".png"))){screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);}
                }finally{screenshot.recycle();}
            }
        }catch(Exception e){System.out.println("Captura seleção QA indisponível.");}
    }
    @Test public void catalogOnlyUntilExplicitMediaSelection() throws Exception{
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        SecureLibrary store=new SecureLibrary(ctx);java.util.List<LibraryCore.Entry> before=store.read();
        try(LocalClip clip=new LocalClip(ctx)){
            store.write(java.util.Arrays.asList(new LibraryCore.Entry("Canal QA Local",clip.url("canal"),"QA","TV ao vivo","file","local-fixture"),
                new LibraryCore.Entry("Filme QA Local",clip.url("filme"),"QA","Filmes","file","local-fixture")));
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
                scenario.onActivity(a->{assertTrue(a.qaCatalogOnly());assertFalse(a.qaPlaybackAreaVisible());assertFalse(containsText(a.getWindow().getDecorView(),"Canal QA Local"));});
                AtomicBoolean width=new AtomicBoolean(false);long layoutEnd=SystemClock.elapsedRealtime()+5000;
                while(SystemClock.elapsedRealtime()<layoutEnd&&!width.get()){scenario.onActivity(a->width.set(a.qaFullCatalogWidth()));SystemClock.sleep(100);}
                assertTrue("Catálogo inicial não ocupa toda a largura",width.get());assertEquals(0,clip.requests.get());captureSelectionQa(ctx,"catalogo-sem-player-qa");
                scenario.onActivity(a->{button(a.getWindow().getDecorView(),"Filmes").performClick();button(a.getWindow().getDecorView(),"Filme QA Local").performClick();assertTrue(a.qaCatalogOnly());});
                assertEquals("Abrir capa não deve iniciar o vídeo",0,clip.requests.get());
                scenario.onActivity(a->button(a.getWindow().getDecorView(),"Assistir").performClick());
                clickActiveDialog("Cancelar");assertEquals("Cancelar não inicia a mídia",0,clip.requests.get());
                scenario.onActivity(a->{assertTrue(a.qaCatalogOnly());button(a.getWindow().getDecorView(),"Assistir").performClick();});
                clickActiveDialog("Reproduzir HTTP");awaitLocalFrame(scenario);
                scenario.onActivity(a->{assertEquals(1500,a.qaStartupBuffer());assertTrue(a.qaCinemaMode());assertTrue(a.qaPlaybackAreaVisible());assertFalse(button(a.getWindow().getDecorView(),"Filmes").isShown());});
                captureSelectionQa(ctx,"player-apos-clique-qa");
                scenario.onActivity(a->{a.onBackPressed();assertTrue(a.qaCatalogOnly());android.widget.Button watch=button(a.getWindow().getDecorView(),"Assistir"),resume=button(a.getWindow().getDecorView(),"Continuar assistindo");assertTrue(watch!=null&&watch.isShown()||resume!=null&&resume.isShown());});
                SystemClock.sleep(200);captureSelectionQa(ctx,"catalogo-apos-parar-qa");
                scenario.onActivity(a->{button(a.getWindow().getDecorView(),"Séries").performClick();assertTrue(a.qaCatalogOnly());});
                assertTrue(clip.requests.get()>0);
                assertTrue("Histórico registrado após primeiro quadro",store.read().stream().anyMatch(e->e.name.equals("Filme QA Local")&&e.lastPlayed>0));
            }
        }finally{store.write(before);}
    }
    @Test public void languagePreferencesApplyToNewPlayback(){
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        String profile=ProfileCore.OWNER,oldAudio=PlaybackLanguages.get(ctx,profile,false),oldText=PlaybackLanguages.get(ctx,profile,true);
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->{a.qaSetLanguages("pt","en");a.startQa(0);assertTrue(a.qaLanguageSelected("pt","en",false));});
            scenario.onActivity(a->{a.qaSetLanguages("es","off");a.startQa(0);assertTrue(a.qaLanguageSelected("es",null,true));});
            assertEquals("es",PlaybackLanguages.get(ctx,profile,false));assertEquals("off",PlaybackLanguages.get(ctx,profile,true));
        }finally{PlaybackLanguages.save(ctx,profile,false,oldAudio);PlaybackLanguages.save(ctx,profile,true,oldText);}
    }
    @Test public void cinemaChromeOverlaysVideoAndRestoresCatalog(){
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->{a.startQaLandscape();assertTrue(a.qaChromeOverVideo());assertTrue(a.qaCinemaMode());assertEquals(1500,a.qaStartupBuffer());a.onBackPressed();assertTrue(a.qaCatalogOnly());assertFalse(a.qaChromeOverVideo());});
        }
    }
    @Test public void playerExperiencePersistsAndApplies(){
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        String p=ProfileCore.OWNER;PlayerExperienceCore.Image oldImage=PlayerExperience.image(ctx,p);PlayerExperienceCore.Captions oldCaptions=PlayerExperience.captions(ctx,p);float oldSpeed=PlayerExperience.speed(ctx,p);boolean oldNext=PlayerExperience.autoNext(ctx,p);
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            PlayerExperience.setImage(ctx,p,PlayerExperienceCore.Image.ZOOM);PlayerExperience.setCaptions(ctx,p,PlayerExperienceCore.Captions.LARGE);PlayerExperience.setSpeed(ctx,p,1.5f);PlayerExperience.setAutoNext(ctx,p,false);
            scenario.onActivity(a->{a.startQa(0);assertEquals(androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM,a.qaResizeMode());assertEquals(1.5f,a.qaPlaybackSpeed(),.001f);assertFalse(a.qaAutoNext());});
            PlayerExperience.setImage(ctx,p,PlayerExperienceCore.Image.FIT);PlayerExperience.setSpeed(ctx,p,1f);PlayerExperience.setAutoNext(ctx,p,true);
            scenario.onActivity(a->{a.startQa(0);assertEquals(androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT,a.qaResizeMode());assertEquals(1f,a.qaPlaybackSpeed(),.001f);assertTrue(a.qaAutoNext());});
        }finally{PlayerExperience.setImage(ctx,p,oldImage);PlayerExperience.setCaptions(ctx,p,oldCaptions);PlayerExperience.setSpeed(ctx,p,oldSpeed);PlayerExperience.setAutoNext(ctx,p,oldNext);}
    }
    @Test public void fullscreenShortcutVisibleOnCompactPlayer(){
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->a.startQa(0));
            AtomicBoolean visible=new AtomicBoolean(false);long deadline=SystemClock.elapsedRealtime()+8000;
            while(!visible.get()&&SystemClock.elapsedRealtime()<deadline){
                scenario.onActivity(a->{
                    android.view.View root=a.getWindow().getDecorView();
                    android.widget.Button full=button(root,"Tela cheia"),stop=button(root,"Parar");
                    android.graphics.Rect f=new android.graphics.Rect(),s=new android.graphics.Rect();
                    visible.set(full!=null&&stop!=null&&full.getWidth()>0&&stop.getWidth()>0&&full.getGlobalVisibleRect(f)&&stop.getGlobalVisibleRect(s)&&f.width()>=full.getWidth()*.9&&s.width()>=stop.getWidth()*.9);
                });
                if(!visible.get())SystemClock.sleep(100);
            }
            assertTrue("Parar e Tela cheia devem estar visíveis sem rolar",visible.get());
            scenario.onActivity(a->{assertTrue(button(a.getWindow().getDecorView(),"Tela cheia").performClick());assertTrue(a.qaChromeOverVideo());a.onBackPressed();if(a.qaPlayerPresent())a.onBackPressed();assertTrue(a.qaCatalogOnly());});
        }
    }

    @Test public void bulkCatalogPrivateIndexedAndValidated() throws Exception {
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        String profile="bulk-fixture-"+java.util.UUID.randomUUID();java.io.File tmp=java.io.File.createTempFile("catalog-test-", ".sqlite",ctx.getCacheDir());
        try {
            try(android.database.sqlite.SQLiteDatabase db=android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(tmp,null)){
                db.execSQL("PRAGMA user_version=1");
                db.execSQL("CREATE TABLE titles(id INTEGER PRIMARY KEY,category TEXT,group_name TEXT,title TEXT,sort_key TEXT,episode_count INT,season_count INT)");
                db.execSQL("CREATE TABLE items(id INTEGER PRIMARY KEY,title_id INT,name TEXT,season INT,episode INT,url TEXT)");
                db.execSQL("CREATE TABLE meta(key TEXT PRIMARY KEY,value TEXT)");
                db.execSQL("INSERT INTO meta VALUES('format','UltraCine-catalog-v1')");
                db.execSQL("INSERT INTO titles VALUES(1,'Doramas','Doramas QA','Dorama Á QA','dorama a qa',2,1),(2,'Filmes','Filmes QA','Filme QA','filme qa',1,0)");
                db.execSQL("INSERT INTO items VALUES(1,1,'Dorama Á QA S01E01',1,1,'https://example.test/qa/1'),(2,1,'Dorama Á QA S01E02',1,2,'https://example.test/qa/2'),(3,2,'Filme QA',0,0,'https://example.test/qa/3')");
            }
            java.io.ByteArrayOutputStream raw=new java.io.ByteArrayOutputStream();
            try(java.util.zip.ZipOutputStream zip=new java.util.zip.ZipOutputStream(raw);java.io.FileInputStream in=new java.io.FileInputStream(tmp)){
                zip.putNextEntry(new java.util.zip.ZipEntry("catalog.sqlite"));byte[] bytes=new byte[8192];int n;while((n=in.read(bytes))!=-1)zip.write(bytes,0,n);zip.closeEntry();
            }
            BulkCatalog.Stats st=BulkCatalog.install(ctx,profile,new java.io.ByteArrayInputStream(raw.toByteArray()));
            assertEquals(2,st.titles);assertEquals(3,st.items);assertTrue(BulkCatalog.available(ctx,profile));assertFalse(BulkCatalog.available(ctx,profile+"-other"));
            assertEquals(0,BulkCatalog.search(ctx,profile,"Animes","",0,36).size());
            assertEquals(1,BulkCatalog.groups(ctx,profile,"Doramas").size());assertEquals("Doramas QA",BulkCatalog.groups(ctx,profile,"Doramas").get(0).name);
            assertEquals(1,BulkCatalog.search(ctx,profile,"Doramas","Doramas QA","",0,36).size());assertEquals(0,BulkCatalog.search(ctx,profile,"Doramas","outro","",0,36).size());
            java.util.List<BulkCatalog.Title> titles=BulkCatalog.search(ctx,profile,"Doramas","DORAMA A",0,36);assertEquals(1,titles.size());
            BulkCatalog.Title title=titles.get(0);assertEquals(java.util.Arrays.asList(1),BulkCatalog.seasons(ctx,profile,title.id));
            java.util.List<BulkCatalog.Item> items=BulkCatalog.items(ctx,profile,title.id,1,0,36);assertEquals(2,items.size());assertEquals(2,BulkCatalog.next(ctx,profile,title.id,items.get(0)).episode);
            assertEquals("Doramas",items.get(0).entry(title).category);assertNull(BulkCatalog.next(ctx,profile,title.id,items.get(1)));
            try{BulkCatalog.install(ctx,profile,new java.io.ByteArrayInputStream(new byte[]{1,2,3}));fail("Arquivo inválido aceito");}catch(java.io.IOException expected){}
            assertEquals(2,BulkCatalog.suggestions(ctx,profile).size());assertEquals(1,BulkCatalog.search(ctx,profile,"Filmes","",0,1).size());
        } finally {BulkCatalog.remove(ctx,profile);tmp.delete();}
    }

    @Test public void bulkContinuationBeyondPreloadAndSeasonBoundaries() throws Exception {
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        String profile=ProfileCore.OWNER;SecureLibrary store=new SecureLibrary(ctx);java.util.List<LibraryCore.Entry> before=store.read();
        assertFalse("Fixture exige catálogo QA isolado",BulkCatalog.available(ctx,profile));
        java.io.File tmp=java.io.File.createTempFile("catalog-next-", ".sqlite",ctx.getCacheDir());
        try(LocalClip clip=new LocalClip(ctx)){
            try(android.database.sqlite.SQLiteDatabase db=android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(tmp,null)){
                db.execSQL("PRAGMA user_version=1");db.execSQL("CREATE TABLE titles(id INTEGER PRIMARY KEY,category TEXT,group_name TEXT,title TEXT,sort_key TEXT,episode_count INT,season_count INT)");
                db.execSQL("CREATE TABLE items(id INTEGER PRIMARY KEY,title_id INT,name TEXT,season INT,episode INT,url TEXT)");
                db.execSQL("CREATE TABLE meta(key TEXT PRIMARY KEY,value TEXT)");db.execSQL("INSERT INTO meta VALUES('format','UltraCine-catalog-v1')");
                db.execSQL("INSERT INTO titles VALUES(1,'Doramas','QA','Dorama Continuidade','dorama continuidade',9,2),(2,'Séries','QA','Série Lacuna','serie lacuna',3,2),(3,'Animes','QA','Anime Ambíguo','anime ambiguo',3,1)");
                int id=1;
                for(int e=1;e<=8;e++)db.execSQL("INSERT INTO items VALUES(?,?,?,?,?,?)",new Object[]{id++,1,"Dorama Continuidade",1,e,clip.url(String.format(java.util.Locale.ROOT,"e%02d",e))});
                db.execSQL("INSERT INTO items VALUES(?,?,?,?,?,?)",new Object[]{id++,1,"Dorama Continuidade",2,1,clip.url("s02e01")});
                db.execSQL("INSERT INTO items VALUES(?,?,?,?,?,?)",new Object[]{id++,2,"Série Lacuna",1,1,clip.url("gap1")});
                db.execSQL("INSERT INTO items VALUES(?,?,?,?,?,?)",new Object[]{id++,2,"Série Lacuna",1,3,clip.url("gap3")});
                db.execSQL("INSERT INTO items VALUES(?,?,?,?,?,?)",new Object[]{id++,2,"Série Lacuna",2,1,clip.url("gapnextseason")});
                db.execSQL("INSERT INTO items VALUES(?,?,?,?,?,?)",new Object[]{id++,3,"Anime Ambíguo",1,1,clip.url("amb1")});
                db.execSQL("INSERT INTO items VALUES(?,?,?,?,?,?)",new Object[]{id++,3,"Anime Ambíguo",1,2,clip.url("amb2a")});
                db.execSQL("INSERT INTO items VALUES(?,?,?,?,?,?)",new Object[]{id++,3,"Anime Ambíguo",1,2,clip.url("amb2b")});
            }
            java.io.ByteArrayOutputStream raw=new java.io.ByteArrayOutputStream();
            try(java.util.zip.ZipOutputStream zip=new java.util.zip.ZipOutputStream(raw);java.io.FileInputStream in=new java.io.FileInputStream(tmp)){
                zip.putNextEntry(new java.util.zip.ZipEntry("catalog.sqlite"));byte[] bytes=new byte[8192];int n;while((n=in.read(bytes))!=-1)zip.write(bytes,0,n);zip.closeEntry();
            }
            BulkCatalog.install(ctx,profile,new java.io.ByteArrayInputStream(raw.toByteArray()));
            BulkCatalog.Title title=BulkCatalog.search(ctx,profile,"Doramas","",0,1).get(0);
            java.util.List<BulkCatalog.Item> episodes=BulkCatalog.items(ctx,profile,title.id,1,0,36);
            LibraryCore.Entry seventh=episodes.get(6).entry(title),eighth=episodes.get(7).entry(title);
            assertEquals(clip.url("e08"),BulkCatalog.nextEpisode(ctx,profile,seventh).url);
            assertEquals(clip.url("s02e01"),BulkCatalog.nextEpisode(ctx,profile,eighth).url);
            assertNull(BulkCatalog.nextEpisode(ctx,profile,BulkCatalog.items(ctx,profile,title.id,2,0,1).get(0).entry(title)));
            assertNull(BulkCatalog.nextEpisode(ctx,profile+"-other",seventh));
            assertNull(BulkCatalog.nextEpisode(ctx,profile,new LibraryCore.Entry(seventh.name,seventh.url,seventh.group,seventh.category,seventh.format,"other")));
            BulkCatalog.Title gap=BulkCatalog.search(ctx,profile,"Séries","",0,1).get(0);
            assertNull(BulkCatalog.nextEpisode(ctx,profile,BulkCatalog.items(ctx,profile,gap.id,1,0,1).get(0).entry(gap)));
            BulkCatalog.Title amb=BulkCatalog.search(ctx,profile,"Animes","",0,1).get(0);
            assertNull(BulkCatalog.nextEpisode(ctx,profile,BulkCatalog.items(ctx,profile,amb.id,1,0,1).get(0).entry(amb)));
            assertEquals(0,clip.requests.get());seventh.favorite=true;store.write(java.util.Collections.singletonList(seventh));
            String intro=profile+"."+ArtworkCore.series(SeriesCore.parse(seventh).key);
            ctx.getSharedPreferences("intro_intervals_v1",android.content.Context.MODE_PRIVATE).edit().putInt(intro+".start",0).putInt(intro+".end",3).commit();
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
                scenario.onActivity(a->{android.view.View root=a.getWindow().getDecorView();button(root,"Favoritos").performClick();android.widget.Button episode=button(root,seventh.name);assertNotNull(episode);episode.performClick();assertTrue(a.qaCatalogOnly());assertNotNull(button(root,"Todas as temporadas e episódios"));button(root,"Assistir").performClick();});
                assertEquals(0,clip.requests.get());clickActiveDialog("Reproduzir HTTP");awaitLocalFrame(scenario);
                scenario.onActivity(a->{android.widget.Button skip=button(a.getWindow().getDecorView(),"Pular abertura");assertNotNull(skip);assertEquals(android.view.View.VISIBLE,skip.getVisibility());skip.performClick();assertTrue("Abertura deve saltar para 3 s",a.qaPosition()>=2900);});
                AtomicBoolean ready=new AtomicBoolean(false);long end=SystemClock.elapsedRealtime()+6000;
                while(SystemClock.elapsedRealtime()<end&&!ready.get()){scenario.onActivity(a->{android.widget.Button next=button(a.getWindow().getDecorView(),"Próximo episódio");ready.set(next!=null&&next.getVisibility()==android.view.View.VISIBLE);});if(!ready.get())SystemClock.sleep(100);}
                assertTrue("Próximo indexado não ficou disponível",ready.get());assertEquals("Não deve pré-carregar outras fontes importadas",1,store.read().stream().filter(BulkCatalog::imported).count());
                ctx.getSharedPreferences("intro_intervals_v1",android.content.Context.MODE_PRIVATE).edit().putBoolean(intro+".auto",true).commit();
                scenario.onActivity(a->button(a.getWindow().getDecorView(),"Próximo episódio").performClick());
                assertFalse("A próxima fonte HTTP não pode abrir sem autorização",clip.paths.contains("/e08.mp4"));clickActiveDialog("Reproduzir HTTP");awaitLocalFrame(scenario);
                AtomicBoolean autoSkipped=new AtomicBoolean(false);long autoDeadline=SystemClock.elapsedRealtime()+5000;
                while(SystemClock.elapsedRealtime()<autoDeadline&&!autoSkipped.get()){scenario.onActivity(a->autoSkipped.set(a.qaIntroAutoExecuted()&&a.qaPosition()>=2900));if(!autoSkipped.get())SystemClock.sleep(100);}
                assertTrue("Abertura configurada deve ser pulada automaticamente",autoSkipped.get());
                ctx.getSharedPreferences("intro_intervals_v1",android.content.Context.MODE_PRIVATE).edit().remove(intro+".auto").commit();
                assertTrue(clip.paths.contains("/e08.mp4"));java.util.List<LibraryCore.Entry> saved=store.read();assertEquals(2,saved.stream().filter(BulkCatalog::imported).count());assertTrue(saved.stream().anyMatch(e->e.url.equals(seventh.url)&&e.favorite));
            }
        }finally{BulkCatalog.remove(ctx,profile);store.write(before);tmp.delete();}
    }

    @Test public void globalImportedSearchAndTvFocusReturn() throws Exception {
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        String profile=ProfileCore.OWNER;SecureLibrary store=new SecureLibrary(ctx);java.util.List<LibraryCore.Entry> before=store.read();
        assertFalse(BulkCatalog.available(ctx,profile));java.io.File tmp=java.io.File.createTempFile("catalog-search-", ".sqlite",ctx.getCacheDir());
        String artworkId=null;
        try{
            try(android.database.sqlite.SQLiteDatabase db=android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(tmp,null)){
                db.execSQL("PRAGMA user_version=1");db.execSQL("CREATE TABLE titles(id INTEGER PRIMARY KEY,category TEXT,group_name TEXT,title TEXT,sort_key TEXT,episode_count INT,season_count INT)");
                db.execSQL("CREATE TABLE items(id INTEGER PRIMARY KEY,title_id INT,name TEXT,season INT,episode INT,url TEXT)");
                db.execSQL("CREATE TABLE meta(key TEXT PRIMARY KEY,value TEXT)");db.execSQL("INSERT INTO meta VALUES('format','UltraCine-catalog-v1')");
                db.execSQL("INSERT INTO titles VALUES(1,'Filmes','QA','Busca QA Aurora','busca qa aurora',1,0),(2,'Doramas','QA','Busca QA Aurora','busca qa aurora',1,1),(3,'Animes','QA','Outro título','outro titulo',1,1)");
                db.execSQL("INSERT INTO items VALUES(1,1,'Busca QA Aurora',0,0,'https://example.test/aurora'),(2,2,'Busca QA Aurora',1,1,'https://example.test/aurora-dorama'),(3,3,'Outro título',1,1,'https://example.test/other')");
            }
            java.io.ByteArrayOutputStream raw=new java.io.ByteArrayOutputStream();
            try(java.util.zip.ZipOutputStream zip=new java.util.zip.ZipOutputStream(raw);java.io.FileInputStream in=new java.io.FileInputStream(tmp)){
                zip.putNextEntry(new java.util.zip.ZipEntry("catalog.sqlite"));byte[] bytes=new byte[8192];int n;while((n=in.read(bytes))!=-1)zip.write(bytes,0,n);zip.closeEntry();
            }
            BulkCatalog.install(ctx,profile,new java.io.ByteArrayInputStream(raw.toByteArray()));store.write(java.util.Collections.emptyList());
            BulkCatalog.Title filmTitle=BulkCatalog.search(ctx,profile,"Filmes","Aurora",0,1).get(0);
            artworkId=filmTitle.artworkId;assertNotNull(artworkId);assertEquals(ArtworkCore.entry(BulkCatalog.items(ctx,profile,filmTitle.id,0,0,1).get(0).entry(filmTitle)),artworkId);
            android.graphics.Bitmap sample=android.graphics.Bitmap.createBitmap(64,96,android.graphics.Bitmap.Config.ARGB_8888);
            sample.eraseColor(0xff214454);java.io.ByteArrayOutputStream jpeg=new java.io.ByteArrayOutputStream();sample.compress(android.graphics.Bitmap.CompressFormat.JPEG,90,jpeg);sample.recycle();
            store.writeArtwork(artworkId,new ArtworkCore.Record("Sinopse QA do catálogo importado",jpeg.toByteArray()));
            BulkCatalog.Title watchedTitle=BulkCatalog.search(ctx,profile,"Animes","Outro",0,1).get(0);
            LibraryCore.Entry watched=BulkCatalog.items(ctx,profile,watchedTitle.id,1,0,1).get(0).entry(watchedTitle);watched.position=120000;watched.lastDuration=600000;watched.lastPlayed=1000;
            store.write(java.util.Collections.singletonList(watched));
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
                AtomicBoolean homeReady=new AtomicBoolean(false);long homeEnd=SystemClock.elapsedRealtime()+8000;
                while(SystemClock.elapsedRealtime()<homeEnd&&!homeReady.get()){scenario.onActivity(a->{android.view.View root=a.getWindow().getDecorView();homeReady.set(a.qaImportedFirst()&&root.findViewWithTag("bulk:1")!=null&&root.findViewWithTag("bulk:3")==null&&containsText(root,"Continuar assistindo")&&containsText(root,"Outro título"));});if(!homeReady.get())SystemClock.sleep(100);}
                assertTrue("Catálogo importado deve preceder sugestões e não repetir título em andamento",homeReady.get());
                scenario.onActivity(a->{android.view.View root=a.getWindow().getDecorView();button(root,"Busca geral").performClick();findEdit(root).setText("Auróra");});
                AtomicBoolean results=new AtomicBoolean(false);long end=SystemClock.elapsedRealtime()+8000;
                while(SystemClock.elapsedRealtime()<end&&!results.get()){scenario.onActivity(a->{android.view.View root=a.getWindow().getDecorView();android.view.View art=root.findViewWithTag("bulk-art:1");results.set(art instanceof android.widget.ImageView&&((android.widget.ImageView)art).getDrawable()!=null&&button(root,"Busca QA Aurora\nFilmes")!=null&&button(root,"Busca QA Aurora\n1 temp. · 1 ep.\nDoramas")!=null&&!containsText(root,"Outro título"));});if(!results.get())SystemClock.sleep(100);}
                assertTrue("Busca global não apresentou resultados de categorias diferentes",results.get());
                scenario.onActivity(a->{android.view.View root=a.getWindow().getDecorView();android.widget.Button film=button(root,"Busca QA Aurora\nFilmes");focusIfTv(a,film);film.performClick();});
                AtomicBoolean details=new AtomicBoolean(false);end=SystemClock.elapsedRealtime()+8000;
                while(SystemClock.elapsedRealtime()<end&&!details.get()){scenario.onActivity(a->{android.view.View root=a.getWindow().getDecorView();details.set(button(root,"Assistir")!=null&&a.qaCatalogOnly()&&containsText(root,"Sinopse QA do catálogo importado"));});if(!details.get())SystemClock.sleep(100);}
                assertTrue("Detalhes do filme não abriram",details.get());
                scenario.onActivity(a->a.onBackPressed());
                AtomicBoolean returned=new AtomicBoolean(false);end=SystemClock.elapsedRealtime()+8000;
                while(SystemClock.elapsedRealtime()<end&&!returned.get()){scenario.onActivity(a->{android.view.View root=a.getWindow().getDecorView();android.widget.Button film=button(root,"Busca QA Aurora\nFilmes");returned.set(film!=null&&(!tv(a)||film.isFocused())&&"Auróra".contentEquals(findEdit(root).getText())&&a.qaCatalogOnly());});if(!returned.get())SystemClock.sleep(100);}
                assertTrue("Busca ou foco não retornaram ao resultado",returned.get());
            }
        }finally{if(artworkId!=null)store.writeArtwork(artworkId,ArtworkCore.empty());BulkCatalog.remove(ctx,profile);store.write(before);tmp.delete();}
    }
    @Test public void quickStartProfileDecodesAndReportsFirstFrame(){
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        PlaybackPolicy.Mode old=PlaybackTuning.mode(ctx);
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->{a.qaSetPlaybackMode("AUTO");a.startQa(0);assertEquals(1500,a.qaStartupBuffer());});
            awaitLocalFrame(scenario);java.util.concurrent.atomic.AtomicLong baseline=new java.util.concurrent.atomic.AtomicLong();
            scenario.onActivity(a->{baseline.set(a.qaFirstFrameMs());assertTrue(baseline.get()>=0);a.qaSetPlaybackMode("QUICK");a.startQa(0);assertTrue(a.qaStartupBuffer()==750||a.qaStartupBuffer()==1000);assertTrue(a.qaVideoLimit()<=1080);});
            awaitLocalFrame(scenario);
            scenario.onActivity(a->{assertTrue(a.qaFirstFrameMs()>=0);android.util.Log.i("UltraCineQA","QA_STARTUP auto_ms="+baseline.get()+" quick_ms="+a.qaFirstFrameMs()+" buffer_ms="+a.qaStartupBuffer());});
        }finally{PlaybackTuning.save(ctx,old);}
    }
    @Test public void sharedCatalogConfirmationAndAtomicImport() throws Exception {
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT>=29);
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        String profile=ProfileCore.OWNER;
        assertFalse(BulkCatalog.available(ctx,profile));
        java.io.File tmp=java.io.File.createTempFile("share-catalog-", ".sqlite",ctx.getCacheDir());
        android.content.ContentResolver cr=ctx.getContentResolver();
        java.util.List<android.net.Uri> media=new java.util.ArrayList<>();
        try{
            try(android.database.sqlite.SQLiteDatabase db=android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(tmp,null)){
                db.execSQL("PRAGMA user_version=1");
                db.execSQL("CREATE TABLE titles(id INTEGER PRIMARY KEY,category TEXT,group_name TEXT,title TEXT,sort_key TEXT,episode_count INT,season_count INT)");
                db.execSQL("CREATE TABLE items(id INTEGER PRIMARY KEY,title_id INT,name TEXT,season INT,episode INT,url TEXT)");
                db.execSQL("CREATE TABLE meta(key TEXT PRIMARY KEY,value TEXT)");
                db.execSQL("INSERT INTO meta VALUES('format','UltraCine-catalog-v1')");
                db.execSQL("INSERT INTO titles VALUES(1,'Filmes','QA','Compartilhamento QA','compartilhamento qa',1,0)");
                db.execSQL("INSERT INTO items VALUES(1,1,'Compartilhamento QA',0,0,'https://example.test/shared-fixture')");
            }
            java.io.ByteArrayOutputStream raw=new java.io.ByteArrayOutputStream();
            try(java.util.zip.ZipOutputStream zip=new java.util.zip.ZipOutputStream(raw);java.io.FileInputStream in=new java.io.FileInputStream(tmp)){
                zip.putNextEntry(new java.util.zip.ZipEntry("catalog.sqlite"));byte[] bytes=new byte[8192];int n;while((n=in.read(bytes))!=-1)zip.write(bytes,0,n);zip.closeEntry();
            }
            String[] names={"fixture.ucatalog","not-catalog.zip","bad.ucatalog"};
            for(int n=0;n<names.length;n++){
                android.content.ContentValues v=new android.content.ContentValues();
                v.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME,names[n]);
                v.put(android.provider.MediaStore.MediaColumns.MIME_TYPE,"application/octet-stream");
                v.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,"Download/UltraCineQA");
                v.put(android.provider.MediaStore.MediaColumns.IS_PENDING,1);
                android.net.Uri uri=cr.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,v);
                assertNotNull(uri);media.add(uri);
                try(java.io.OutputStream out=cr.openOutputStream(uri)){assertNotNull(out);out.write(n==2?new byte[]{0,1,2,3}:raw.toByteArray());}
                v.clear();v.put(android.provider.MediaStore.MediaColumns.IS_PENDING,0);cr.update(uri,v,null,null);
            }
            android.content.Intent share=new android.content.Intent(android.content.Intent.ACTION_SEND).setType("application/octet-stream")
                .putExtra(android.content.Intent.EXTRA_STREAM,media.get(0)).setPackage(ctx.getPackageName()).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
            assertNotNull("Compartilhamento deve aparecer no sistema",share.resolveActivity(ctx.getPackageManager()));
            share.setClass(ctx,MainActivity.class);
            try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(share)){
                scenario.onActivity(a->{assertTrue(a.qaCatalogImportOffered());assertFalse(BulkCatalog.available(ctx,profile));assertNotNull(button(a.getWindow().getDecorView(),"Importar meu catálogo"));a.qaConfirmSharedCatalog(false);});
                awaitSharedCatalogIdle(scenario);assertFalse(BulkCatalog.available(ctx,profile));
                scenario.onActivity(a->{android.view.View root=a.getWindow().getDecorView();button(root,"Filmes").performClick();assertNotNull(button(root,"Importar meu catálogo"));button(root,"Séries").performClick();assertNotNull(button(root,"Importar meu catálogo"));button(root,"Início").performClick();assertNotNull(button(root,"Importar meu catálogo"));});
                scenario.onActivity(a->{a.onNewIntent(new android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(android.net.Uri.parse("https://example.test/no"),"application/vnd.ultracine.catalog"));assertFalse(a.qaCatalogImportOffered());});
                scenario.onActivity(a->{a.onNewIntent(share);assertTrue(a.qaCatalogImportOffered());a.qaConfirmSharedCatalog(true);});
                awaitSharedCatalogIdle(scenario);
                assertEquals("Compartilhamento QA",BulkCatalog.search(ctx,profile,"Filmes","",0,1).get(0).name);
                assertEquals(1L,BulkCatalog.countTitles(ctx,profile,null));assertEquals(1L,BulkCatalog.countTitles(ctx,profile,"Filmes"));assertEquals(0L,BulkCatalog.countTitles(ctx,profile,"Séries"));
                AtomicBoolean summaryReady=new AtomicBoolean(false);long summaryDeadline=SystemClock.elapsedRealtime()+8000;
                while(SystemClock.elapsedRealtime()<summaryDeadline&&!summaryReady.get()){scenario.onActivity(a->{android.view.View root=a.getWindow().getDecorView();summaryReady.set(button(root,"Importar meu catálogo")==null&&containsText(root,"1 título cadastrado")&&root.findViewWithTag("bulk:1")!=null);});if(!summaryReady.get())SystemClock.sleep(100);}
                assertTrue("A página inicial deve confirmar que o catálogo foi importado",summaryReady.get());
                for(int n=1;n<media.size();n++){
                    final android.net.Uri uri=media.get(n);
                    final android.content.Intent invalid=new android.content.Intent(android.content.Intent.ACTION_SEND).setType("application/octet-stream").putExtra(android.content.Intent.EXTRA_STREAM,uri);
                    scenario.onActivity(a->{a.onNewIntent(invalid);assertTrue(a.qaCatalogImportOffered());a.qaConfirmSharedCatalog(true);});
                    awaitSharedCatalogIdle(scenario);
                    assertEquals("Catálogo anterior preservado","Compartilhamento QA",BulkCatalog.search(ctx,profile,"Filmes","",0,1).get(0).name);
                }
                android.content.Intent view=new android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(media.get(0),"application/vnd.ultracine.catalog").setPackage(ctx.getPackageName());
                assertNotNull("Abertura direta MIME próprio",view.resolveActivity(ctx.getPackageManager()));
                scenario.onActivity(a->{a.onNewIntent(view);assertTrue(a.qaCatalogImportOffered());a.qaConfirmSharedCatalog(false);});
                awaitSharedCatalogIdle(scenario);
                android.util.Log.i("UltraCineQA","QA_CATALOG_SHARE confirm=true cancel=true invalid_preserved=true content_only=true");
                android.util.Log.i("UltraCineQA","QA_CATALOG_ONBOARDING home=true films=true series=true imported_count=true");
            }
        }finally{
            BulkCatalog.remove(ctx,profile);tmp.delete();
            for(android.net.Uri uri:media)try{cr.delete(uri,null,null);}catch(Exception ignored){}
        }
    }
    private void awaitSharedCatalogIdle(ActivityScenario<MainActivity> scenario){
        AtomicBoolean idle=new AtomicBoolean(false);long until=SystemClock.elapsedRealtime()+12000;
        while(SystemClock.elapsedRealtime()<until&&!idle.get()){
            scenario.onActivity(a->idle.set(!a.qaCatalogImportBusy()&&!a.qaCatalogImportOffered()));
            if(!idle.get())SystemClock.sleep(100);
        }
        assertTrue("Importação compartilhada não terminou",idle.get());
    }
    @Test public void catalogScaleAndAtomicReplacement() throws Exception{
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        String profile="qa-scale-"+java.util.UUID.randomUUID(),other="qa-isolated-"+java.util.UUID.randomUUID();
        java.io.File dbFile=java.io.File.createTempFile("uc-scale-", ".sqlite",ctx.getCacheDir()),zipFile=java.io.File.createTempFile("uc-scale-", ".zip",ctx.getCacheDir());
        try{
            try(android.database.sqlite.SQLiteDatabase db=android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(dbFile,null)){
                db.execSQL("PRAGMA user_version=1");
                db.beginTransaction();
                try{
                    db.execSQL("CREATE TABLE titles(id INTEGER PRIMARY KEY,category TEXT NOT NULL,group_name TEXT NOT NULL,title TEXT NOT NULL,sort_key TEXT NOT NULL,episode_count INTEGER NOT NULL,season_count INTEGER NOT NULL)");
                    db.execSQL("CREATE TABLE items(id INTEGER PRIMARY KEY,title_id INTEGER NOT NULL,name TEXT NOT NULL,season INTEGER NOT NULL,episode INTEGER NOT NULL,url TEXT NOT NULL)");
                    db.execSQL("CREATE TABLE meta(key TEXT PRIMARY KEY,value TEXT NOT NULL)");
                    db.execSQL("INSERT INTO meta VALUES('format','UltraCine-catalog-v1')");
                    db.execSQL("WITH RECURSIVE seq(x) AS (SELECT 1 UNION ALL SELECT x+1 FROM seq WHERE x<73304) INSERT INTO titles SELECT x,CASE WHEN x<=61732 THEN 'Filmes' WHEN x<=69469 THEN 'Séries' WHEN x<=71873 THEN 'Infantil' WHEN x<=72156 THEN 'Animes' ELSE 'Doramas' END,printf('QA %02d',x%12),printf('Título QA %06d',x),printf('titulo qa %06d',x),CASE WHEN x<=61732 THEN 1 WHEN x<=71194 THEN 26 ELSE 25 END,CASE WHEN x<=61732 THEN 0 ELSE 1 END FROM seq");
                    db.execSQL("WITH RECURSIVE ep(n) AS (SELECT 1 UNION ALL SELECT n+1 FROM ep WHERE n<26) INSERT INTO items SELECT (t.id-1)*26+ep.n,t.id,t.title,CASE WHEN t.season_count=0 THEN 0 ELSE 1 END,CASE WHEN t.season_count=0 THEN 0 ELSE ep.n END,printf('https://example.test/qa/%d/%d.mp4',t.id,ep.n) FROM titles t CROSS JOIN ep WHERE ep.n<=t.episode_count");
                    db.execSQL("CREATE INDEX titles_category_sort ON titles(category,sort_key,id)");
                    db.execSQL("CREATE INDEX titles_sort ON titles(sort_key,id)");
                    db.execSQL("CREATE INDEX titles_category_group ON titles(category,group_name)");
                    db.execSQL("CREATE INDEX items_title_season ON items(title_id,season,episode,id)");
                    db.setTransactionSuccessful();
                }finally{db.endTransaction();}
            }
            try(java.util.zip.ZipOutputStream zip=new java.util.zip.ZipOutputStream(new java.io.BufferedOutputStream(new java.io.FileOutputStream(zipFile)));java.io.InputStream in=new java.io.BufferedInputStream(new java.io.FileInputStream(dbFile))){
                zip.putNextEntry(new java.util.zip.ZipEntry("catalog.sqlite"));byte[] chunks=new byte[65536];int n;while((n=in.read(chunks))!=-1)zip.write(chunks,0,n);zip.closeEntry();
            }
            long started=SystemClock.elapsedRealtime();
            BulkCatalog.Stats stats;
            try(java.io.InputStream in=new java.io.FileInputStream(zipFile)){stats=BulkCatalog.install(ctx,profile,in);}
            long importMs=SystemClock.elapsedRealtime()-started;assertEquals(73304,stats.titles);assertEquals(360494,stats.items);
            assertTrue(BulkCatalog.available(ctx,profile));assertFalse(BulkCatalog.available(ctx,other));
            started=SystemClock.elapsedRealtime();
            java.util.List<BulkCatalog.Title> p1=BulkCatalog.search(ctx,profile,"Filmes","",0,36),p2=BulkCatalog.search(ctx,profile,"Filmes","",36,36);
            long pagesMs=SystemClock.elapsedRealtime()-started;assertEquals(36,p1.size());assertEquals(36,p2.size());
            java.util.HashSet<Long> keys=new java.util.HashSet<>();for(BulkCatalog.Title t:p1){assertNotNull(t.artworkId);assertTrue(keys.add(t.id));}for(BulkCatalog.Title t:p2)assertTrue(keys.add(t.id));
            int totalGroups=0;for(BulkCatalog.Group g:BulkCatalog.groups(ctx,profile,"Filmes"))totalGroups+=g.count;assertEquals(61732,totalGroups);
            assertEquals(10,BulkCatalog.suggestions(ctx,profile).size());
            started=SystemClock.elapsedRealtime();
            java.util.List<BulkCatalog.Title> search=BulkCatalog.search(ctx,profile,"Séries","TÍTULO QA 069469",0,37);
            long queryMs=SystemClock.elapsedRealtime()-started;assertEquals(1,search.size());BulkCatalog.Title title=search.get(0);assertEquals(69469L,title.id);
            assertEquals(26,title.items);assertEquals(1,title.seasons);
            java.util.List<BulkCatalog.Item> episodes=BulkCatalog.items(ctx,profile,title.id,1,0,37);
            assertEquals(26,episodes.size());assertEquals(java.util.Collections.singletonList(1),BulkCatalog.seasons(ctx,profile,title.id));
            started=SystemClock.elapsedRealtime();
            LibraryCore.Entry next=BulkCatalog.nextEpisode(ctx,profile,episodes.get(0).entry(title));
            long nextMs=SystemClock.elapsedRealtime()-started;assertNotNull(next);assertEquals(episodes.get(1).entry(title).url,next.url);
            assertNull(BulkCatalog.nextEpisode(ctx,profile,episodes.get(25).entry(title)));
            try{BulkCatalog.install(ctx,profile,new java.io.ByteArrayInputStream(new byte[]{0,1,2,3}));fail("Importação inválida aceita");}catch(java.io.IOException expected){}
            assertTrue(BulkCatalog.available(ctx,profile));assertEquals(title.id,BulkCatalog.search(ctx,profile,"Séries","TÍTULO QA 069469",0,1).get(0).id);
            android.util.Log.i("UltraCineQA","QA_CATALOG_SCALE titles="+stats.titles+" items="+stats.items+" import_ms="+importMs+" two_pages_ms="+pagesMs+" search_ms="+queryMs+" next_ms="+nextMs+" atomic_reject=true");
        }finally{
            BulkCatalog.remove(ctx,profile);BulkCatalog.remove(ctx,other);dbFile.delete();zipFile.delete();
        }
    }
    @Test public void decodeMp4(){decodeAndAdvance(0);}
    @Test public void decodeHls(){decodeAndAdvance(1);}
    @Test public void decodeDash(){decodeAndAdvance(2);}
}
