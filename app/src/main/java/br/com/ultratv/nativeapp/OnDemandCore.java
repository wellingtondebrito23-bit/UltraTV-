package br.com.ultratv.nativeapp;
import java.util.*;
/** On-demand view only: opening a view never mutates the encrypted library. */
public final class OnDemandCore {
    public static final String HOME="Início";
    private static final Set<String> TABS=new HashSet<>(Arrays.asList(HOME,"Filmes","Séries","Infantil","Animes","Doramas","Favoritos","Continuar","Todos","A revisar"));
    private OnDemandCore(){}
    public static boolean allowed(LibraryCore.Entry entry){return entry!=null&&!"Rádios".equals(entry.category)&&!"Esportes".equals(entry.category)&&!LibraryCore.live(entry);}
    public static List<LibraryCore.Entry> visible(List<LibraryCore.Entry> source){
        List<LibraryCore.Entry> out=new ArrayList<>();for(LibraryCore.Entry e:source)if(allowed(e))out.add(e);return out;
    }
    public static String tab(String target){return TABS.contains(target)?target:HOME;}
    public static int progress(LibraryCore.Entry e){
        if(e==null||e.position<=0||e.lastDuration<=0||e.position>=e.lastDuration)return -1;
        return Math.min(99,Math.max(1,(int)(100.0*e.position/e.lastDuration)));
    }
    public static LibraryCore.Entry featured(List<LibraryCore.Entry> source){
        List<LibraryCore.Entry> picks=suggested(source,12);
        for(LibraryCore.Entry e:picks)if(OpenCatalog.illustration(e)>=0)return e;
        if(!picks.isEmpty())return picks.get(0);
        return null;
    }
    private static List<LibraryCore.Entry> history(List<LibraryCore.Entry> source,int limit,boolean resume){
        List<LibraryCore.Entry> out=new ArrayList<>();
        for(LibraryCore.Entry e:source)if(allowed(e)&&OpenCatalog.landscape(e)&&(resume?e.position>0:e.position<=0&&e.lastPlayed>0))out.add(e);
        Collections.sort(out,(a,b)->Long.compare(b.lastPlayed,a.lastPlayed));
        return limited(out,limit);
    }
    private static List<LibraryCore.Entry> limited(List<LibraryCore.Entry> rows,int limit){return new ArrayList<>(rows.subList(0,Math.min(rows.size(),Math.max(0,limit))));}
    public static List<LibraryCore.Entry> resume(List<LibraryCore.Entry> source,int limit){return history(source,limit,true);}
    public static List<LibraryCore.Entry> recent(List<LibraryCore.Entry> source,int limit){return history(source,limit,false);}
    private static int score(Map<String,Integer> affinity,String category){Integer value=affinity.get(category);return value==null?0:value;}
    public static List<LibraryCore.Entry> suggested(List<LibraryCore.Entry> source,int limit){
        Map<String,Integer> affinity=new HashMap<>();List<LibraryCore.Entry> eligible=new ArrayList<>();Set<SeriesCore.Key> watched=new HashSet<>();
        for(LibraryCore.Entry e:source)if(allowed(e)&&OpenCatalog.landscape(e)){
            if(e.favorite||e.lastPlayed>0||e.position>0)affinity.put(e.category,Math.min(1000,score(affinity,e.category)+(e.favorite?3:1)));
            if(e.lastPlayed>0||e.position>0){SeriesCore.Episode p=SeriesCore.parse(e);if(p!=null)watched.add(p.key);}
            else eligible.add(e);
        }
        Collections.sort(eligible,(a,b)->Integer.compare(score(affinity,b.category),score(affinity,a.category)));
        List<LibraryCore.Entry> out=new ArrayList<>();Set<Object> seen=new HashSet<>();
        for(LibraryCore.Entry e:eligible){
            if(out.size()>=Math.max(0,limit))break;
            SeriesCore.Episode p=SeriesCore.parse(e);if(p!=null&&watched.contains(p.key))continue;
            Object id=p!=null?p.key:e.category+"|"+LibraryCore.normalize(e.name);
            if(seen.add(id))out.add(e);
        }
        return out;
    }
}
