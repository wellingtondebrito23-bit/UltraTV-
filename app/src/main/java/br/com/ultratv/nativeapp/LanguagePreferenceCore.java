package br.com.ultratv.nativeapp;
/** Canonical, profile-local language choices; never a promise a source has the requested track. */
public final class LanguagePreferenceCore {
    private LanguagePreferenceCore(){}
    public static final String AUTO="auto",OFF="off";
    private static final String[] CODES={AUTO,"pt","en","es","ja","ko","fr","it","de"};
    private static final String[] LABELS={"Automático / padrão","Português","Inglês","Espanhol","Japonês","Coreano","Francês","Italiano","Alemão"};
    public static String normalize(String code,boolean text){
        if(text&&OFF.equals(code))return OFF;
        for(String c:CODES)if(c.equals(code))return c;
        return AUTO;
    }
    public static String[] codes(boolean text){
        String[] v=new String[CODES.length+(text?1:0)];System.arraycopy(CODES,0,v,0,CODES.length);if(text)v[CODES.length]=OFF;return v;
    }
    public static String[] labels(boolean text){
        String[] v=new String[LABELS.length+(text?1:0)];System.arraycopy(LABELS,0,v,0,LABELS.length);if(text)v[LABELS.length]="Desativadas";return v;
    }
    public static String language(String code,boolean text){String c=normalize(code,text);return AUTO.equals(c)||OFF.equals(c)?null:c;}
    public static boolean disabled(String code){return OFF.equals(normalize(code,true));}
    public static int index(String code,boolean text){String normalized=normalize(code,text);String[] v=codes(text);for(int i=0;i<v.length;i++)if(v[i].equals(normalized))return i;return 0;}
}
