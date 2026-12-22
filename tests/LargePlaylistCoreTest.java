import br.com.ultratv.nativeapp.*;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
public final class LargePlaylistCoreTest {
    private static int n;
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("PASS | "+what);n++;}
    private static LargePlaylistCore.Result scan(String txt,String cat,String query,boolean http,int max,List<LibraryCore.Entry> existing)throws Exception{
        return LargePlaylistCore.scan(new ByteArrayInputStream(txt.getBytes(StandardCharsets.UTF_8)),cat,query,http,max,existing);
    }
    private static void reject(String txt,String cat,String query,String what)throws Exception{
        try{scan(txt,cat,query,false,2,Collections.emptyList());throw new AssertionError(what);}catch(IOException expected){check(true,what);}
    }
    private static final String M3U="\uFEFF#EXTM3U\r\n#EXTINF:-1 tvg-id=\"a\" group-title = \"TV ao vivo\",Notícias São Paulo\r\nhttps://example.test/a.m3u8\n#EXTINF:-1 group-title='Filmes',Filme Sintético\nhttps://example.test/b\n#EXTINF:-1 group-title=\"TV ao vivo\",Notícias B\nhttp://example.test/c\n#EXTINF:-1 group-title=\"TV ao vivo\",Notícias repetidas\nhttps://example.test/a.m3u8\nfile:///private/local\n#EXTINF:-1 group-title=\"TV ao vivo\",Notícias C\nhttps://example.test/d\n";
    public static void main(String[] args)throws Exception{
        List<LibraryCore.Entry> empty=Collections.emptyList();
        LargePlaylistCore.Result r=scan(M3U,"TV ao vivo","noticias",false,2,empty);
        check(r.total==6&&r.https==4&&r.http==1&&r.invalid==1,"Contagem HTTPS, HTTP e inválidos sem acesso à rede");
        check(r.rows.size()==2&&r.duplicates==1&&r.matched==3,"Filtro sem acentos e deduplicação local");
        check(r.rows.get(0).tvgId.equals("a")&&r.rows.get(0).format.equals("hls"),"Metadados EPG preservados");
        check(r.rows.stream().allMatch(e->LibraryCore.permitted(e.url,false)),"HTTP excluído por padrão");
        r=scan(M3U,"TV ao vivo","noticias",true,1,empty);
        check(r.rows.size()==1&&r.omitted==2&&r.duplicates==1,"Lote limitado sem guardar todo catálogo");
        r=scan(M3U,"TV ao vivo","noticias",true,2,Collections.singletonList(new LibraryCore.Entry("Já existe","https://example.test/a.m3u8","","TV ao vivo","hls","")));
        check(r.rows.size()==2&&r.duplicates==2&&r.rows.stream().anyMatch(e->LibraryCore.cleartext(e.url)),"HTTP opcional e registros existentes preservados");
        r=scan(M3U,"Filmes","",false,10,empty);check(r.rows.size()==1&&r.rows.get(0).name.equals("Filme Sintético"),"Categoria e atributo de aspas simples");
        LargePlaylistCore.Result first=scan(M3U,"TV ao vivo","noticias",false,1,empty),second=scan(M3U,"Filmes","",false,1,empty),changed=scan(M3U+"\n", "Filmes","",false,1,empty);
        check(first.rows.get(0).batch.equals(second.rows.get(0).batch)&&!first.rows.get(0).batch.equals(changed.rows.get(0).batch),"Lotes do mesmo arquivo têm origem estável; arquivo alterado possui outra origem");
        String annotated="#EXTM3U\n#EXT-X-SESSION-DATA:DATA-ID=\"test\",VALUE=\"fixture\"\n#EXTINF:-1 group-title=\"TV ao vivo\",Sintético\nhttps://example.test/live";
        check(scan(annotated,"TV ao vivo","",false,10,empty).rows.size()==1&&LibraryCore.parse(annotated,null).size()==1,"Metadado SESSION-DATA aceito sem confundir catálogo com HLS");
        reject(M3U,"Todos","","Filtro obrigatório para impedir importação indiscriminada");
        reject("not a playlist","Filmes","","Cabeçalho inválido rejeitado");
        reject("#EXTM3U\n#EXT-X-TARGETDURATION:6\nhttps://example.test/s.ts","Filmes","","Manifesto HLS não confundido com catálogo");
        reject("#EXTM3U\n"+"x".repeat(LargePlaylistCore.MAX_LINE+1),"Filmes","","Linha excessiva causa rejeição segura");
        reject("#EXTM3U\nabc\u0000def","Filmes","","Texto com byte nulo rejeitado");
        // 320k generated records; the fixture is generated lazily and is not a bundled list.
        final int count=320000;InputStream generated=new InputStream(){
            byte[] next="#EXTM3U\n".getBytes(StandardCharsets.UTF_8);int off=0,k=0;
            private boolean advance(){if(off<next.length)return true;if(k==count)return false;k++;next=("#EXTINF:-1 tvg-id=\"id"+k+"\" group-title=\"TV ao vivo\", Canal Sintético "+k+" "+"a".repeat(150)+"\nhttps://example.test/channel/"+k+".m3u8\n").getBytes(StandardCharsets.UTF_8);off=0;return true;}
            public int read(){return advance()?next[off++]&255:-1;}
            public int read(byte[] b,int p,int len){if(!advance())return -1;int wrote=0;while(wrote<len&&advance()){int c=Math.min(len-wrote,next.length-off);System.arraycopy(next,off,b,p+wrote,c);off+=c;wrote+=c;}return wrote;}
        };
        long start=System.nanoTime();
        r=LargePlaylistCore.scan(generated,"TV ao vivo","sintetico",false,1000,empty);
        check(r.total==count&&r.rows.size()==1000&&r.omitted==count-1000,"320 mil registros sintéticos analisados em fluxo, lote de 1.000");
        System.out.println("Bancada streaming: "+((System.nanoTime()-start)/1000000)+" ms");
        System.out.println("TOTAL LARGE "+n+" testes aprovados.");
    }
}
