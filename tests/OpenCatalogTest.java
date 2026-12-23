import br.com.ultratv.nativeapp.*;
import java.util.*;
public class OpenCatalogTest {
    static void check(boolean ok,String m){if(!ok)throw new AssertionError(m);}
    public static void main(String[] args){
        List<LibraryCore.Entry> rows=OpenCatalog.entries();
        check(rows.size()==5,"five works");
        check(rows.stream().filter(e->e.category.equals("Filmes")).count()==3,"three films");
        check(rows.stream().filter(e->e.category.equals("Séries")).count()==2,"two episodes");
        check(rows.stream().allMatch(e->LibraryCore.permitted(e.url,false)&&OpenCatalog.landscape(e)&&OpenCatalog.work(e).licenseUrl.startsWith("https://creativecommons.org/")),"authorized HTTPS metadata");
        check(LibraryCore.nextEpisode(rows.get(3),rows)==rows.get(4),"next episode");
        rows.get(0).favorite=true;rows.get(0).position=5000;OpenCatalog.addMissing(rows);
        check(rows.size()==5&&rows.get(0).favorite&&rows.get(0).position==5000,"no duplication or lost state");
        check(!OpenCatalog.landscape(new LibraryCore.Entry("TV","https://example.org/stream.m3u8","","TV ao vivo","hls","")),"live stays responsive");
        check(!OpenCatalog.landscape(new LibraryCore.Entry("Radio","https://example.org/audio","","Rádios","auto","")),"radio stays responsive");
        System.out.println("OpenCatalogTest: 8 checks OK");
    }
}
