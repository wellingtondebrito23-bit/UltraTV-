package br.com.ultratv.nativeapp;

import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import androidx.media3.common.util.UnstableApi;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
@UnstableApi
public class BundledCatalogTest {
    private boolean contains(View v,String s){
        if(v instanceof TextView && s.contentEquals(((TextView)v).getText()))return true;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)if(contains(g.getChildAt(i),s))return true;}return false;
    }
    private Button button(View v,String s){
        if(v instanceof Button&&s.contentEquals(((Button)v).getText()))return (Button)v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){Button x=button(g.getChildAt(i),s);if(x!=null)return x;}}return null;
    }
    private void await(ActivityScenario<MainActivity> s,java.util.function.Predicate<MainActivity> p){
        AtomicBoolean ok=new AtomicBoolean(false);long end=SystemClock.elapsedRealtime()+15000;
        while(SystemClock.elapsedRealtime()<end&&!ok.get()){s.onActivity(a->ok.set(p.test(a)));if(!ok.get())SystemClock.sleep(100);}
        assertTrue("O catálogo integrado não apareceu",ok.get());
    }
    @Test public void bundledFirstStartAndRespectRemoval() throws Exception {
        android.content.Context ctx=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertFalse(BulkCatalog.available(ctx,ProfileCore.OWNER));assertFalse(BulkCatalog.bundledHandled(ctx));
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            await(scenario,a->{View root=a.getWindow().getDecorView();return BulkCatalog.available(ctx,ProfileCore.OWNER)&&contains(root,"2 títulos cadastrados")&&root.findViewWithTag("bulk:1")!=null&&root.findViewWithTag("bulk:2")!=null;});
            assertTrue(BulkCatalog.bundledHandled(ctx));assertEquals(2L,BulkCatalog.countTitles(ctx,ProfileCore.OWNER,null));
            assertEquals(1L,BulkCatalog.countTitles(ctx,ProfileCore.OWNER,"Filmes"));assertEquals(1L,BulkCatalog.countTitles(ctx,ProfileCore.OWNER,"Séries"));
            scenario.onActivity(a->{View root=a.getWindow().getDecorView();assertNull(button(root,"Importar meu catálogo"));button(root,"Filmes").performClick();});
            await(scenario,a->a.getWindow().getDecorView().findViewWithTag("bulk:1")!=null);
            scenario.onActivity(a->button(a.getWindow().getDecorView(),"Séries").performClick());
            await(scenario,a->a.getWindow().getDecorView().findViewWithTag("bulk:2")!=null);
        }
        BulkCatalog.remove(ctx,ProfileCore.OWNER);
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            await(scenario,a->button(a.getWindow().getDecorView(),"Importar meu catálogo")!=null);
            SystemClock.sleep(1500);assertFalse(BulkCatalog.available(ctx,ProfileCore.OWNER));
            assertTrue(BulkCatalog.bundledHandled(ctx));
        }
        android.util.Log.i("UltraCineQA","QA_BUNDLED_CATALOG first_start=true films=true series=true explicit_removal_respected=true");
    }
}
