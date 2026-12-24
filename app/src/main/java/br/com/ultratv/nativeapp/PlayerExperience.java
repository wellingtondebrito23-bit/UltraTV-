package br.com.ultratv.nativeapp;
import android.content.Context;
import android.content.SharedPreferences;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.SubtitleView;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.common.util.UnstableApi;
@UnstableApi
final class PlayerExperience {
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("player_experience_v2",Context.MODE_PRIVATE);}
    private static String key(String profile,String k){return profile+"."+k;}
    static boolean autoNext(Context c,String p){return prefs(c).getBoolean(key(p,"next"),true);}
    static boolean gestures(Context c,String p){return prefs(c).getBoolean(key(p,"gestures"),true);}
    static void setAutoNext(Context c,String p,boolean b){prefs(c).edit().putBoolean(key(p,"next"),b).apply();}
    static void setGestures(Context c,String p,boolean b){prefs(c).edit().putBoolean(key(p,"gestures"),b).apply();}
    static PlayerExperienceCore.Image image(Context c,String p){return PlayerExperienceCore.image(prefs(c).getString(key(p,"image"),"FIT"));}
    static PlayerExperienceCore.Captions captions(Context c,String p){return PlayerExperienceCore.captions(prefs(c).getString(key(p,"captions"),"SYSTEM"));}
    static float speed(Context c,String p){return PlayerExperienceCore.speed(prefs(c).getFloat(key(p,"speed"),1f));}
    static void setImage(Context c,String p,PlayerExperienceCore.Image v){prefs(c).edit().putString(key(p,"image"),v.name()).apply();}
    static void setCaptions(Context c,String p,PlayerExperienceCore.Captions v){prefs(c).edit().putString(key(p,"captions"),v.name()).apply();}
    static void setSpeed(Context c,String p,float v){prefs(c).edit().putFloat(key(p,"speed"),PlayerExperienceCore.speed(v)).apply();}
    static void apply(Context c,String p,PlayerView video){
        video.setResizeMode(image(c,p)==PlayerExperienceCore.Image.ZOOM?AspectRatioFrameLayout.RESIZE_MODE_ZOOM:AspectRatioFrameLayout.RESIZE_MODE_FIT);
        SubtitleView s=video.getSubtitleView();
        if(s!=null){s.setUserDefaultStyle();float size=PlayerExperienceCore.captionSize(captions(c,p));if(size>0)s.setFractionalTextSize(size);else s.setUserDefaultTextSize();}
    }
}
