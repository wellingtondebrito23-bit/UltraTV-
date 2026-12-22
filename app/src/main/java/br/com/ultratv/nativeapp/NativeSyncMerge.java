package br.com.ultratv.nativeapp;
import java.io.IOException;
import java.util.*;

/** Receiving a vault never deletes a source. Local records remain authoritative unless state replacement is explicitly selected. */
public final class NativeSyncMerge {
    private NativeSyncMerge(){}
    public static LibraryCore.Entry copy(LibraryCore.Entry e){
        LibraryCore.Entry c=new LibraryCore.Entry(e.name,e.url,e.group,e.category,e.format,e.batch,e.tvgId);c.favorite=e.favorite;c.position=e.position;c.lastPlayed=e.lastPlayed;return c;
    }
    public static final class Plan {
        public final List<LibraryCore.Entry> rows;public final int added,duplicates,changed,http;
        Plan(List<LibraryCore.Entry> r,int a,int d,int c,int h){rows=r;added=a;duplicates=d;changed=c;http=h;}
    }
    public static Plan merge(List<LibraryCore.Entry> active,List<LibraryCore.Entry> remote,boolean remoteState)throws IOException{
        List<LibraryCore.Entry> result=new ArrayList<>();Map<String,LibraryCore.Entry> known=new HashMap<>();
        for(LibraryCore.Entry e:active){LibraryCore.Entry c=copy(e);String url=LibraryCore.source(c.url,null);if(url==null||known.put(url,c)!=null)throw new IOException("Biblioteca local inválida.");result.add(c);}
        int added=0,duplicates=0,changed=0,http=0;
        for(LibraryCore.Entry e:remote){
            String url=LibraryCore.source(e.url,null);if(url==null)throw new IOException("Fonte remota inválida.");
            LibraryCore.Entry local=known.get(url);
            if(local!=null){duplicates++;if(remoteState&&(local.favorite!=e.favorite||local.position!=e.position)){local.favorite=e.favorite;local.position=e.position;changed++;}continue;}
            if(result.size()>=LibraryCore.MAX_ITEMS)throw new IOException("A mesclagem excede 10.000 fontes.");
            LibraryCore.Entry c=copy(e);known.put(url,c);result.add(c);added++;if(LibraryCore.cleartext(url))http++;
        }
        return new Plan(result,added,duplicates,changed,http);
    }
}
