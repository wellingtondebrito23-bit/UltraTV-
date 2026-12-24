package br.com.ultratv.nativeapp;

import android.app.ActivityManager;
import android.content.Context;
import androidx.media3.common.TrackSelectionParameters;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;

@UnstableApi
final class PlaybackTuning {
    private static final String PREF="device_playback_v1", KEY="mode";
    static PlaybackPolicy.Mode mode(Context context){
        return PlaybackPolicy.Mode.parse(context.getSharedPreferences(PREF,Context.MODE_PRIVATE).getString(KEY,"AUTO"));
    }
    static void save(Context context,PlaybackPolicy.Mode mode){
        context.getSharedPreferences(PREF,Context.MODE_PRIVATE).edit().putString(KEY,mode.name()).apply();
    }
    static boolean lowMemory(Context c){
        ActivityManager manager=(ActivityManager)c.getSystemService(Context.ACTIVITY_SERVICE);
        return manager!=null&&(manager.isLowRamDevice()||manager.getMemoryClass()<=128);
    }
    static PlaybackPolicy policy(Context c,boolean multi){
        return policy(c,multi,false);
    }
    static PlaybackPolicy policy(Context c,boolean multi,boolean live){return PlaybackPolicy.of(mode(c),lowMemory(c),multi,live);}
    static DefaultLoadControl load(PlaybackPolicy p){
        DefaultLoadControl.Builder b=new DefaultLoadControl.Builder()
            .setBufferDurationsMs(p.minMs,p.maxMs,p.startMs,p.rebufferMs);
        if(p.targetBytes>0)b.setTargetBufferBytes(p.targetBytes).setPrioritizeTimeOverSizeThresholds(false);
        return b.build();
    }
    static void apply(ExoPlayer p,PlaybackPolicy policy){
        TrackSelectionParameters.Builder b=p.getTrackSelectionParameters().buildUpon()
            .clearOverridesOfType(androidx.media3.common.C.TRACK_TYPE_VIDEO)
            .setMaxVideoSize(policy.width,policy.height).setMaxVideoBitrate(policy.bitrate);
        p.setTrackSelectionParameters(b.build());
    }
}
