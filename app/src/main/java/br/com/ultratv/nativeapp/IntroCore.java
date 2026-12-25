package br.com.ultratv.nativeapp;
/** A manual, per-series opening interval: never claims to detect the credits. */
final class IntroCore {
    static final int DEFAULT_END=90;
    static boolean valid(int start,int end){return start>=0&&end>start&&end<=600;}
    static long target(long position,long duration,boolean seekable,int start,int end){
        if(!seekable||!valid(start,end)||position<start*1000L||position>=end*1000L||duration<=end*1000L)return -1;
        return end*1000L;
    }
}
