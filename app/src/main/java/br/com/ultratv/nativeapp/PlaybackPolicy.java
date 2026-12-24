package br.com.ultratv.nativeapp;

/** Playback preferences are local device settings, never part of exported library data. */
public final class PlaybackPolicy {
    public enum Mode {
        AUTO("Automático"), BALANCED("Equilibrado"), ECONOMY("Economia de dados"), QUICK("Início rápido");
        public final String label;
        Mode(String label){this.label=label;}
        public static Mode parse(String value){
            if(value!=null)for(Mode m:values())if(m.name().equals(value))return m;
            return AUTO;
        }
    }
    public final int width,height,bitrate,minMs,maxMs,startMs,rebufferMs,targetBytes;
    private PlaybackPolicy(int w,int h,int b,int min,int max,int start,int rebuffer,int bytes){
        width=w;height=h;bitrate=b;minMs=min;maxMs=max;startMs=start;rebufferMs=rebuffer;targetBytes=bytes;
    }
    /** Prefer compact buffers on low-memory devices and split-screen. Byte targets are not hard caps. */
    public static PlaybackPolicy of(Mode mode,boolean lowMemory,boolean multi){return of(mode,lowMemory,multi,false);}
    /** Live profiles trade a smaller initial buffer for quicker channel changes. */
    public static PlaybackPolicy of(Mode mode,boolean lowMemory,boolean multi,boolean live){
        if(mode==null)mode=Mode.AUTO;
        int w=Integer.MAX_VALUE,h=Integer.MAX_VALUE,b=Integer.MAX_VALUE;
        if(mode==Mode.BALANCED||mode==Mode.QUICK){w=1920;h=1080;b=6_000_000;}
        if(mode==Mode.ECONOMY){w=854;h=480;b=1_200_000;}
        if(lowMemory||multi){w=Math.min(w,1280);h=Math.min(h,720);b=Math.min(b,3_000_000);}
        if(multi)return new PlaybackPolicy(w,h,b,8000,20000,1500,2500,16*1024*1024);
        if(live)return new PlaybackPolicy(w,h,b,lowMemory?7000:10000,(lowMemory||mode==Mode.ECONOMY)?18000:30000,750,2000,lowMemory||mode==Mode.ECONOMY?24*1024*1024:-1);
        if(lowMemory||mode==Mode.ECONOMY)return new PlaybackPolicy(w,h,b,10000,25000,mode==Mode.QUICK?1000:1500,3000,24*1024*1024);
        return new PlaybackPolicy(w,h,b,15000,45000,mode==Mode.QUICK?750:1500,3500,-1);
    }
    public String target(){
        return height==Integer.MAX_VALUE?"Sem resolução preferencial":("Até "+height+"p • "+(bitrate/1000)+" kbps preferenciais");
    }
    public static String videoLabel(int width,int height,int bitrate){
        String res=width>0&&height>0?width+" × "+height:"Não disponível";
        return res+(bitrate>0?" • "+bitrate/1000+" kbps":"");
    }
    public static long bufferSeconds(long bufferedMs){return Math.max(0,bufferedMs)/1000;}
}
