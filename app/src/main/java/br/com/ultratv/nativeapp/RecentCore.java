package br.com.ultratv.nativeapp;

import java.util.*;

/** Viewing history scoped to the already authorized active profile. Never includes synthetic QA. */
public final class RecentCore {
    private RecentCore(){}
    public static final int MAX_RECENT=30;
    public static long validTime(long value,long now){return value>0&&value<=now+300000L?value:0;}
    public static List<LibraryCore.Entry> channels(Collection<LibraryCore.Entry> rows,LibraryCore.Entry exclude,long now){
        List<LibraryCore.Entry> result=new ArrayList<>();
        for(LibraryCore.Entry e:rows)if(e!=exclude&&LibraryCore.live(e)&&validTime(e.lastPlayed,now)>0)result.add(e);
        result.sort((a,b)->{int cmp=Long.compare(b.lastPlayed,a.lastPlayed);return cmp!=0?cmp:LibraryCore.normalize(a.name).compareTo(LibraryCore.normalize(b.name));});
        return new ArrayList<>(result.subList(0,Math.min(result.size(),MAX_RECENT)));
    }
    public static List<LibraryCore.Entry> favorites(Collection<LibraryCore.Entry> rows){
        List<LibraryCore.Entry> out=new ArrayList<>();for(LibraryCore.Entry e:rows)if(LibraryCore.live(e)&&e.favorite)out.add(e);return out;
    }
}
