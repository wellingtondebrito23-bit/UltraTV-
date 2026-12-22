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
        if(v instanceof android.widget.Button&&label.contentEquals(((android.widget.Button)v).getText()))return (android.widget.Button)v;
        if(v instanceof android.view.ViewGroup){android.view.ViewGroup g=(android.view.ViewGroup)v;for(int i=0;i<g.getChildCount();i++){android.widget.Button b=button(g.getChildAt(i),label);if(b!=null)return b;}}
        return null;
    }
    @Test public void navigation(){
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->{
                android.view.View root=a.getWindow().getDecorView();
                android.widget.Button home=button(root,"Início"),films=button(root,"Filmes"),series=button(root,"Séries"),list=button(root,"Minha lista"),settings=button(root,"Configurações");
                assertNotNull(home);assertNotNull(films);assertNotNull(series);assertNotNull(list);assertNotNull(settings);
                assertTrue(home.isSelected());films.performClick();assertTrue(films.isSelected());assertFalse(home.isSelected());
                series.performClick();assertTrue(series.isSelected());list.performClick();assertTrue(list.isSelected());
                home.performClick();assertTrue(home.isSelected());assertNotNull(button(root,"Adicionar fontes"));
            });
        }
    }
    @Test public void fullscreenReturnsToNavigation(){
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(a->{
                android.view.View root=a.getWindow().getDecorView();
                android.widget.Button home=button(root,"Início");
                assertNotNull(home);home.performClick();
                a.startQa(0);
                android.widget.Button full=button(root,"Tela cheia");
                assertNotNull(full);full.performClick();assertFalse(home.isShown());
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
    @Test public void decodeMp4(){decodeAndAdvance(0);}
    @Test public void decodeHls(){decodeAndAdvance(1);}
    @Test public void decodeDash(){decodeAndAdvance(2);}
}
