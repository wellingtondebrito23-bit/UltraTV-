package br.com.ultratv.nativeapp;
import java.util.*;
/** Curated openly licensed actual works; remote playback still depends on connectivity/codec. */
public final class OpenCatalog {
    private OpenCatalog(){}
    public static final class Work {
        final String name,url,group,category; public final String credit,license,licenseUrl,source,synopsis;
        Work(String name,String url,String group,String category,String credit,String license,String licenseUrl,String source,String synopsis){
            this.name=name;this.url=url;this.group=group;this.category=category;this.credit=credit;this.license=license;this.licenseUrl=licenseUrl;this.source=source;this.synopsis=synopsis;
        }
        LibraryCore.Entry entry(){return new LibraryCore.Entry(name,url,group,category,"file","ultratv-open-v1");}
    }
    private static final Work[] WORKS={
        new Work("Spring","https://upload.wikimedia.org/wikipedia/commons/a/a5/Spring_-_Blender_Open_Movie.webm","Animação • catálogo aberto","Filmes","© Blender Foundation | cloud.blender.org/spring","CC BY 4.0","https://creativecommons.org/licenses/by/4.0/","https://commons.wikimedia.org/wiki/File:Spring_-_Blender_Open_Movie.webm","Curta de fantasia e animação, 7 min."),
        new Work("Elephants Dream","https://upload.wikimedia.org/wikipedia/commons/0/02/Elephants_Dream%28HQ%29.webm","Ficção científica • catálogo aberto","Filmes","Blender Foundation / Orange Open Movie Project","CC BY-SA 2.5","https://creativecommons.org/licenses/by-sa/2.5/","https://commons.wikimedia.org/wiki/File:Elephants_Dream%28HQ%29.webm","Curta de animação, 10 min."),
        new Work("Tears of Steel","https://upload.wikimedia.org/wikipedia/commons/c/cb/Tears_of_Steel_1080p.webm","Ficção científica • catálogo aberto","Filmes","© Blender Foundation | mango.blender.org","CC BY 3.0","https://creativecommons.org/licenses/by/3.0/","https://commons.wikimedia.org/wiki/File:Tears_of_Steel_1080p.webm","Curta de ficção científica, 12 min."),
        new Work("Caminandes S01E02 - Gran Dillama","https://upload.wikimedia.org/wikipedia/commons/7/7c/Caminandes_-_Gran_Dillama_-_Blender_Foundation%27s_new_Open_Movie.webm","Caminandes • catálogo aberto","Séries","© caminandes.com / Blender Institute","CC BY-SA 3.0","https://creativecommons.org/licenses/by-sa/3.0/","https://commons.wikimedia.org/wiki/File:Caminandes_-_Gran_Dillama_-_Blender_Foundation%27s_new_Open_Movie.webm","Episódio 2 da série animada Caminandes, 2 min."),
        new Work("Caminandes S01E03 - Llamigos","https://upload.wikimedia.org/wikipedia/commons/a/ab/Caminandes_3_-_Llamigos_-_Blender_Animated_Short.webm","Caminandes • catálogo aberto","Séries","Blender / Caminandes 3: Llamigos","CC BY 3.0","https://creativecommons.org/licenses/by/3.0/","https://commons.wikimedia.org/wiki/File:Caminandes_3_-_Llamigos_-_Blender_Animated_Short.webm","Episódio 3 da série animada Caminandes, 2 min."),
        new Work("Big Buck Bunny","https://upload.wikimedia.org/wikipedia/commons/8/88/Big_Buck_Bunny_alt.webm","Animação • catálogo aberto","Infantil","Blender Foundation / Peach Open Movie Project","CC BY 3.0","https://creativecommons.org/licenses/by/3.0/","https://commons.wikimedia.org/wiki/File:Big_Buck_Bunny_alt.webm","Curta de animação, aproximadamente 10 min.")
    };
    public static List<LibraryCore.Entry> entries(){List<LibraryCore.Entry> out=new ArrayList<>();for(Work w:WORKS)out.add(w.entry());return out;}
    public static Work work(LibraryCore.Entry e){if(e!=null)for(Work w:WORKS)if(w.url.equals(e.url))return w;return null;}
    public static int illustration(LibraryCore.Entry e){Work w=work(e);if(w==null)return -1;switch(w.name){case "Spring":return 0;case "Elephants Dream":return 1;case "Tears of Steel":return 2;default:return w.name.startsWith("Caminandes ")?3:-1;}}
    public static boolean landscape(LibraryCore.Entry e){return e!=null&&!LibraryCore.live(e)&&Arrays.asList("Filmes","Séries","Animes","Infantil","Esportes").contains(e.category);}
    public static void addMissing(List<LibraryCore.Entry> target){for(LibraryCore.Entry e:LibraryCore.plan(target,entries()).fresh)if(target.size()<LibraryCore.MAX_ITEMS)target.add(e);}
}
