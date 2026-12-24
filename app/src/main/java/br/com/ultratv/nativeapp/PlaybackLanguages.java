package br.com.ultratv.nativeapp;
import android.content.Context;
import android.content.SharedPreferences;
import androidx.media3.common.C;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
@UnstableApi
final class PlaybackLanguages {
    private static final String PREF="profile_playback_languages_v1";
    static String get(Context ctx,String profile,boolean text){
        return LanguagePreferenceCore.normalize(ctx.getSharedPreferences(PREF,Context.MODE_PRIVATE).getString(profile+(text?".text":".audio"),LanguagePreferenceCore.AUTO),text);
    }
    static void save(Context ctx,String profile,boolean text,String value){
        ctx.getSharedPreferences(PREF,Context.MODE_PRIVATE).edit().putString(profile+(text?".text":".audio"),LanguagePreferenceCore.normalize(value,text)).apply();
    }
    static void apply(Context ctx,String profile,ExoPlayer player){
        TrackSelectionParameters.Builder b=player.getTrackSelectionParameters().buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO).clearOverridesOfType(C.TRACK_TYPE_TEXT);
        String audio=get(ctx,profile,false),text=get(ctx,profile,true);
        b.setPreferredAudioLanguage(LanguagePreferenceCore.language(audio,false));
        b.setPreferredTextLanguage(LanguagePreferenceCore.language(text,true));
        b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT,LanguagePreferenceCore.disabled(text));
        player.setTrackSelectionParameters(b.build());
    }
}
