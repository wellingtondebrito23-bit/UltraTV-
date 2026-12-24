package br.com.ultratv.nativeapp;

import java.util.*;

/** Immutable text index of the active profile; flags and progress stay on live Entry objects. */
public final class CatalogIndex {
    private static final class Indexed {
        final LibraryCore.Entry entry;final String text,name,group;
        Indexed(LibraryCore.Entry e){entry=e;name=LibraryCore.normalize(e.name);group=LibraryCore.normalize(e.group);text=name+" "+group+" "+LibraryCore.normalize(e.category);}
    }
    private final List<Indexed> rows,alphabetical;
    private final Map<SeriesCore.Key,SeriesCore.Series> seriesByKey=new HashMap<>();
    private final SeriesCore.Catalog series;
    public CatalogIndex(Collection<LibraryCore.Entry> active){
        rows=new ArrayList<>(active.size());List<LibraryCore.Entry> episodes=new ArrayList<>();
        for(LibraryCore.Entry e:active){rows.add(new Indexed(e));if(SeriesCore.episodic(e.category))episodes.add(e);}
        alphabetical=new ArrayList<>(rows);
        Collections.sort(alphabetical,(a,b)->{int cmp=a.name.compareTo(b.name);if(cmp==0)cmp=a.group.compareTo(b.group);return cmp==0?a.entry.name.compareTo(b.entry.name):cmp;});
        series=SeriesCore.organize(episodes);for(SeriesCore.Series s:series.series)seriesByKey.put(s.key,s);
    }
    private static boolean category(LibraryCore.Entry e,String c){
        if("Todos".equals(c))return true;if("Favoritos".equals(c))return e.favorite;if("Continuar".equals(c))return e.position>0;
        return "TV ao vivo".equals(c)?LibraryCore.live(e):c.equals(e.category);
    }
    public List<LibraryCore.Entry> search(String category,String query,String group,boolean az,boolean favoritesFirst){
        String[] terms=LibraryCore.normalize(query).split("\\s+");
        List<LibraryCore.Entry> out=new ArrayList<>(),fav=new ArrayList<>();
        for(Indexed i:az?alphabetical:rows){
            LibraryCore.Entry e=i.entry;if(!category(e,category)||group!=null&&!group.equals(e.group))continue;
            boolean matches=true;for(String term:terms)if(!i.text.contains(term)){matches=false;break;}
            if(matches){if(favoritesFirst&&e.favorite)fav.add(e);else out.add(e);}
        }
        if(!fav.isEmpty()){fav.addAll(out);return fav;}return out;
    }
    public List<String> groups(String category){
        Set<String> groups=new TreeSet<>((a,b)->{int cmp=LibraryCore.normalize(a).compareTo(LibraryCore.normalize(b));return cmp==0?a.compareTo(b):cmp;});
        for(Indexed i:rows)if(category(i.entry,category))groups.add(i.entry.group);
        return new ArrayList<>(groups);
    }
    public SeriesCore.Series series(SeriesCore.Key k){return seriesByKey.get(k);}
    public SeriesCore.Catalog seriesMatching(Collection<LibraryCore.Entry> hits){
        Set<LibraryCore.Entry> found=Collections.newSetFromMap(new IdentityHashMap<>());found.addAll(hits);
        List<SeriesCore.Series> matches=new ArrayList<>();for(SeriesCore.Series s:series.series){for(SeriesCore.Episode e:s.episodes)if(found.contains(e.entry)){matches.add(s);break;}}
        List<LibraryCore.Entry> other=new ArrayList<>();for(LibraryCore.Entry e:hits)if(SeriesCore.parse(e)==null)other.add(e);
        return new SeriesCore.Catalog(matches,other);
    }
}
