package br.com.ultratv.nativeapp;
/** Manual or explicitly configured automatic opening interval. No audio/video recognition. */
final class IntroCore {
    static final int DEFAULT_END=90;
    static boolean valid(int start,int end){return start>=0&&end>start&&end<=600;}
    static long target(long position,long duration,boolean seekable,int start,int end){
        if(!seekable||!valid(start,end)||position<start*1000L||position>=end*1000L||duration<=end*1000L)return -1;
        return end*1000L;
    }
    static long autoTarget(long position,long duration,boolean seekable,int start,int end,boolean optedIn,boolean confirmed,boolean handled){
        // Automatic skipping never acts on a guessed default or a late resume in the middle of an intro.
        if(!optedIn||!confirmed||handled||position>start*1000L+4000L)return -1;
        return target(position,duration,seekable,start,end);
    }
}
