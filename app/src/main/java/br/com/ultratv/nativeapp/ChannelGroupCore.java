package br.com.ultratv.nativeapp;
import java.net.URI;
import java.util.*;
/** Conservative visual grouping. Never changes library records, favorites or playback URLs. */
public final class ChannelGroupCore {
    private ChannelGroupCore(){}
    private static List<String> key(LibraryCore.Entry e){
        if(e==null||!LibraryCore.live(e)||e.batch==null||e.batch.isEmpty()||e.tvgId==null||e.tvgId.trim().isEmpty()||e.name==null||e.name.trim().isEmpty())return null;
        return Arrays.asList(e.batch,e.tvgId.trim(),LibraryCore.normalize(e.name),e.category,LibraryCore.normalize(e.group));
    }
    public static final class Group {
        public final LibraryCore.Entry first;
        public final List<LibraryCore.Entry> sources=new ArrayList<>();
        private Group(LibraryCore.Entry e){first=e;sources.add(e);}
        public LibraryCore.Entry representative(LibraryCore.Entry current){
            if(sources.contains(current))return current;
            return first;
        }
    }
    public static List<Group> group(List<LibraryCore.Entry> rows){
        Map<List<String>,Group> known=new HashMap<>();List<Group> result=new ArrayList<>();
        for(LibraryCore.Entry e:rows){
            List<String> k=key(e);Group g=k==null?null:known.get(k);
            if(g==null){g=new Group(e);result.add(g);if(k!=null)known.put(k,g);}else g.sources.add(e);
        }
        return result;
    }
    public static List<LibraryCore.Entry> alternatives(List<LibraryCore.Entry> rows,LibraryCore.Entry entry){
        List<LibraryCore.Entry> result=new ArrayList<>();List<String> k=key(entry);
        if(k==null)return result;
        for(LibraryCore.Entry e:rows)if(k.equals(key(e)))result.add(e);
        return result;
    }
    public static String label(LibraryCore.Entry e,int n){
        String host="fonte";try{String v=new URI(e.url).getHost();if(v!=null)host=v;}catch(Exception ignored){}
        return "Fonte "+(n+1)+" • "+host+" • "+(LibraryCore.cleartext(e.url)?"HTTP":"HTTPS")+(e.favorite?" • favorita":"");
    }
}
