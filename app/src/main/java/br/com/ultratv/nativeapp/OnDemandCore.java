package br.com.ultratv.nativeapp;
import java.util.*;
/** A filtered view only: never mutate the encrypted library, profile or backup. */
public final class OnDemandCore {
    public static final String HOME="Filmes";
    private static final Set<String> TABS=new HashSet<>(Arrays.asList("Filmes","Séries","Esportes","Infantil","Animes","Rádios","Favoritos","Continuar","Todos","A revisar"));
    private OnDemandCore(){}
    public static boolean allowed(LibraryCore.Entry entry){return entry!=null&&!LibraryCore.live(entry);}
    public static List<LibraryCore.Entry> visible(List<LibraryCore.Entry> source){
        List<LibraryCore.Entry> out=new ArrayList<>();for(LibraryCore.Entry e:source)if(allowed(e))out.add(e);return out;
    }
    public static String tab(String target){return TABS.contains(target)?target:HOME;}
}
