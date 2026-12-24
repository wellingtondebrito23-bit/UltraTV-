package br.com.ultratv.nativeapp;
/** Device/profile-safe playback choices. Pure Java so policy can be tested off-device. */
public final class PlayerExperienceCore {
    private PlayerExperienceCore(){}
    public enum Image { FIT, ZOOM }
    public enum Captions { SYSTEM, SMALL, MEDIUM, LARGE }
    public static Image image(String s){try{return Image.valueOf(s);}catch(Exception e){return Image.FIT;}}
    public static Captions captions(String s){try{return Captions.valueOf(s);}catch(Exception e){return Captions.SYSTEM;}}
    public static float captionSize(Captions s){switch(s==null?Captions.SYSTEM:s){case SMALL:return .043f;case MEDIUM:return .0533f;case LARGE:return .070f;default:return 0;}}
    public static float speed(float s){for(float n:new float[]{.75f,1f,1.25f,1.5f,2f})if(Math.abs(s-n)<.001f)return n;return 1f;}
    public static long seek(long position,long duration,long delta){if(duration<=0)return Math.max(0,position);long p=Math.max(0,Math.min(position,duration));return delta<0?Math.max(0,p+Math.max(delta,-p)):Math.min(duration,p+Math.min(delta,duration-p));}
    public static float adjusted(float initial,float distance,float extent,float minimum){if(!Float.isFinite(initial)||!Float.isFinite(distance)||!Float.isFinite(extent)||extent<=0)return Math.max(minimum,Math.min(1f,Float.isFinite(initial)?initial:minimum));return Math.max(minimum,Math.min(1f,initial+distance/extent));}
    public static boolean autoNext(boolean preference,boolean foreground,boolean pip,boolean finished,boolean hasNext){return preference&&foreground&&!pip&&finished&&hasNext;}
}
