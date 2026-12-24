package br.com.ultratv.nativeapp;
/** Scheduling policy for the fixed provider. No background network and no automatic imports. */
public final class OfficialRefreshCore {
    private OfficialRefreshCore(){}
    public static final long INTERVAL_MS=24L*60*60*1000, CLOCK_TOLERANCE_MS=5L*60*1000;
    public static final long RETRY_MS=60L*60*1000;
    public static boolean due(boolean enabled,long lastAttempt,long now,boolean foreground,boolean idle,boolean pending,boolean allowed){
        return due(enabled,lastAttempt,now,false,foreground,idle,pending,allowed);
    }
    public static boolean due(boolean enabled,long lastAttempt,long now,boolean failed,boolean foreground,boolean idle,boolean pending,boolean allowed){
        if(!enabled||!foreground||!idle||pending||!allowed||now<=0)return false;
        return lastAttempt<=0||lastAttempt>now+CLOCK_TOLERANCE_MS||(now>=lastAttempt&&now-lastAttempt>=(failed?RETRY_MS:INTERVAL_MS));
    }
}
