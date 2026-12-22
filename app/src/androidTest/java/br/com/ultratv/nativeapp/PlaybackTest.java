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
    @Test public void decodeMp4(){decodeAndAdvance(0);}
    @Test public void decodeHls(){decodeAndAdvance(1);}
    @Test public void decodeDash(){decodeAndAdvance(2);}
}
