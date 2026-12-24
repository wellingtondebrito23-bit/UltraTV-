package br.com.ultratv.nativeapp;

import java.util.*;
import java.util.regex.*;

/** Recognizes only unambiguous episode labels; never mixes library origins. */
public final class SeriesCore {
    private SeriesCore(){}
    private static final Pattern[] PATTERNS={
        Pattern.compile("^(.+?)\\s+[st](\\d{1,3})\\s*e(?:p)?(\\d{1,4})(?![\\p{L}\\p{N}])",Pattern.CASE_INSENSITIVE),
        Pattern.compile("^(.+?)\\s+(\\d{1,3})x(\\d{1,4})(?![\\p{L}\\p{N}])",Pattern.CASE_INSENSITIVE),
        Pattern.compile("^(.+?)\\s+temporada\\s+(\\d{1,3})\\s*[-–:]?\\s*epis[oó]dio\\s+(\\d{1,4})(?![\\p{L}\\p{N}])",Pattern.CASE_INSENSITIVE)
    };
    public static final class Key {
        public final String batch,group,title,category;
        Key(String batch,String group,String title,String category){this.batch=batch;this.group=group;this.title=title;this.category=category;}
        @Override public boolean equals(Object o){if(!(o instanceof Key))return false;Key k=(Key)o;return batch.equals(k.batch)&&group.equals(k.group)&&title.equals(k.title)&&category.equals(k.category);}
        @Override public int hashCode(){return Objects.hash(batch,group,title,category);}
    }
    public static final class Episode {
        public final LibraryCore.Entry entry;public final Key key;public final String title;public final int season,number;
        Episode(LibraryCore.Entry e,Key k,String t,int s,int n){entry=e;key=k;title=t;season=s;number=n;}
    }
    public static boolean episodic(String category){return "Séries".equals(category)||"Doramas".equals(category)||"Animes".equals(category)||"Infantil".equals(category);}
    public static Episode parse(LibraryCore.Entry e){
        if(e==null||!episodic(e.category)||LibraryCore.live(e)||e.batch==null||e.batch.isEmpty())return null;
        for(Pattern p:PATTERNS){Matcher m=p.matcher(e.name);if(m.find()){
            String title=m.group(1).trim();int season=Integer.parseInt(m.group(2)),episode=Integer.parseInt(m.group(3));
            if(title.isEmpty()||season<1||episode<1)return null;
            return new Episode(e,new Key(e.batch,LibraryCore.normalize(e.group),LibraryCore.normalize(title),e.category),title,season,episode);
        }}
        return null;
    }
    public static final class Series {
        public final Key key;public final String title,group;public final List<Episode> episodes;public final SortedSet<Integer> seasons;
        Series(Key k,String title,String group,List<Episode> rows){
            key=k;this.title=title;this.group=group;Collections.sort(rows,(a,b)->{int cmp=Integer.compare(a.season,b.season);if(cmp==0)cmp=Integer.compare(a.number,b.number);return cmp==0?a.entry.name.compareTo(b.entry.name):cmp;});
            episodes=Collections.unmodifiableList(rows);SortedSet<Integer> ss=new TreeSet<>();for(Episode e:rows)ss.add(e.season);seasons=Collections.unmodifiableSortedSet(ss);
        }
        public List<LibraryCore.Entry> entries(int season){List<LibraryCore.Entry> out=new ArrayList<>();for(Episode e:episodes)if(season==0||e.season==season)out.add(e.entry);return out;}
        public boolean hasFavorite(){for(Episode e:episodes)if(e.entry.favorite)return true;return false;}
        public LibraryCore.Entry resume(){
            LibraryCore.Entry active=null;
            for(Episode e:episodes)if(e.entry.position>0){if(active!=null)return null;active=e.entry;}
            if(active!=null)return active;if(episodes.isEmpty())return null;
            Episode first=episodes.get(0);
            if(episodes.size()>1){Episode second=episodes.get(1);if(first.season==second.season&&first.number==second.number)return null;}
            return first.entry;
        }
    }
    public static final class Catalog {
        public final List<Series> series;public final List<LibraryCore.Entry> ungrouped;
        Catalog(List<Series> a,List<LibraryCore.Entry> b){series=Collections.unmodifiableList(a);ungrouped=Collections.unmodifiableList(b);}
    }
    public static Catalog organize(Collection<LibraryCore.Entry> input){
        Map<Key,List<Episode>> byKey=new LinkedHashMap<>();List<LibraryCore.Entry> other=new ArrayList<>();
        for(LibraryCore.Entry e:input){Episode p=parse(e);if(p==null)other.add(e);else{List<Episode> values=byKey.get(p.key);if(values==null){values=new ArrayList<>();byKey.put(p.key,values);}values.add(p);}}
        List<Series> groups=new ArrayList<>();
        for(Map.Entry<Key,List<Episode>> e:byKey.entrySet()){Episode first=e.getValue().get(0);groups.add(new Series(e.getKey(),first.title,first.entry.group,e.getValue()));}
        Collections.sort(groups,(a,b)->{int cmp=a.key.title.compareTo(b.key.title);if(cmp==0)cmp=a.key.group.compareTo(b.key.group);return cmp==0?a.key.batch.compareTo(b.key.batch):cmp;});return new Catalog(groups,other);
    }
    public static LibraryCore.Entry next(LibraryCore.Entry current,Collection<LibraryCore.Entry> all){
        Episode a=parse(current);if(a==null)return null;LibraryCore.Entry match=null;
        for(LibraryCore.Entry e:all){Episode b=parse(e);if(b!=null&&a.key.equals(b.key)&&a.season==b.season&&b.number==a.number+1){if(match!=null)return null;match=e;}}
        return match;
    }
}
