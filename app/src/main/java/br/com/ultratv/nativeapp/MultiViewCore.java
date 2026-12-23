package br.com.ultratv.nativeapp;
import java.util.*;
/** Two distinct authorized HTTPS live streams, selected explicitly. */
public final class MultiViewCore {
    private MultiViewCore(){}
    public static List<LibraryCore.Entry> eligible(List<LibraryCore.Entry> rows){
        List<LibraryCore.Entry> result=new ArrayList<>();Set<String> seen=new HashSet<>();
        for(LibraryCore.Entry e:rows)if(LibraryCore.live(e)&&LibraryCore.permitted(e.url,false)&&seen.add(LibraryCore.source(e.url,null)))result.add(e);
        return LibraryCore.organizeChannels(result,null,true);
    }
    public static boolean hasPair(List<LibraryCore.Entry> rows){
        String first=null;
        for(LibraryCore.Entry e:rows)if(LibraryCore.live(e)&&LibraryCore.permitted(e.url,false)){
            String key=LibraryCore.source(e.url,null);if(first==null)first=key;else if(!first.equals(key))return true;
        }
        return false;
    }
    public static boolean valid(LibraryCore.Entry a,LibraryCore.Entry b,List<LibraryCore.Entry> rows){
        if(a==null||b==null||a==b||!rows.contains(a)||!rows.contains(b)||!LibraryCore.live(a)||!LibraryCore.live(b)||!LibraryCore.permitted(a.url,false)||!LibraryCore.permitted(b.url,false))return false;
        return !LibraryCore.source(a.url,null).equals(LibraryCore.source(b.url,null));
    }
}
