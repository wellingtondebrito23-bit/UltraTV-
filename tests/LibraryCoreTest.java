import br.com.ultratv.nativeapp.LibraryCore;
import br.com.ultratv.nativeapp.LibraryCore.Entry;
import java.util.*;

public class LibraryCoreTest {
    static int checks=0;
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);checks++;System.out.println("PASS | "+label);}
    static void fails(Runnable r,String label){try{r.run();throw new AssertionError(label);}catch(IllegalArgumentException e){check(true,label);}}
    public static void main(String[] args){
        String body="\uFEFF#EXTM3U\n#EXTINF:-1 group-title=\"Filmes\",Ação, parte 1\n../video.mp4\n#EXTINF:-1,fonte HTTP\nhttp://example.test/canal\n#EXTINF:-1,insegura\nhttps://name:secret@example.test/no\n#EXTINF:-1,Cópia\nhttps://example.test/video.mp4";
        List<Entry> parsed=LibraryCore.parse(body,"https://example.test/list/a.m3u");
        check(parsed.size()==3,"M3U BOM, URL relativa e rejeição de usuário/senha");
        check(parsed.get(0).name.equals("Ação, parte 1")&&parsed.get(0).category.equals("Filmes"),"Nome com vírgula e categoria");
        check(LibraryCore.cleartext(parsed.get(1).url),"HTTP identificado");
        check(!LibraryCore.permitted(parsed.get(1).url,false)&&LibraryCore.permitted(parsed.get(1).url,true),"HTTP somente após autorização");
        check(!LibraryCore.permitted("file:///sdcard/test",true)&&!LibraryCore.permitted("javascript:alert(1)",true),"Esquemas não permitidos");
        Entry old=parsed.get(0);old.favorite=true;old.position=12345;
        LibraryCore.Plan result=LibraryCore.plan(Collections.singletonList(old),parsed);
        check(result.fresh.size()==1&&result.duplicates==2&&result.http==1,"Deduplicação preserva biblioteca");
        check(old.favorite&&old.position==12345,"Favoritos e progresso não sobrescritos");
        check(LibraryCore.search(parsed,"Filmes","acao").size()==1,"Busca por acento e categoria");
        check(LibraryCore.search(parsed,"Favoritos","").size()==1&&LibraryCore.search(parsed,"Continuar","").size()==1,"Favoritos e retomada");
        String hls="#EXTM3U\n#EXT-X-VERSION:3\n#EXTINF:5,\nsegment.ts\n#EXT-X-ENDLIST";
        fails(()->LibraryCore.parse(hls,null),"Manifesto local não cadastra fragmentos");
        List<Entry> remote=LibraryCore.parse(hls,"https://example.test/hls.m3u8");
        check(remote.size()==1&&remote.get(0).format.equals("hls"),"Manifesto remoto cadastrado como fonte única");
        fails(()->LibraryCore.parse("<html>erro</html>",null),"HTML rejeitado");
        fails(()->LibraryCore.parse("#EXTM3U\n"+("https://example.test/a\n").repeat(10001),null),"Limite de 10 mil fontes");
        fails(()->LibraryCore.parse("#EXTM3U\nhttps://user:pass@example.test/x",null),"Não permite credenciais embutidas");
        check(LibraryCore.format("https://example.test/stream.mpd?key=synthetic").equals("dash"),"Identificação DASH com query");
        check(LibraryCore.format("https://example.test/stream.m3u8?key=synthetic").equals("hls"),"Identificação HLS com query");
        Entry a=new Entry("Série A S01E01","https://example.test/1","Grupo A","Séries","auto","batch"),
            b=new Entry("Série A S01E02","https://example.test/2","Grupo A","Séries","auto","batch"),
            c=new Entry("Série A S01E02","https://example.test/3","Outro","Séries","auto","other");
        check(LibraryCore.nextEpisode(a,Arrays.asList(a,b,c))==b,"Próximo episódio somente no mesmo lote/grupo");
        Entry dup=new Entry("Série A S01E02","https://example.test/4","Grupo A","Séries","auto","batch");
        check(LibraryCore.nextEpisode(a,Arrays.asList(a,b,dup))==null,"Não avança se houver ambiguidade");
        check(LibraryCore.nextEpisode(a,Arrays.asList(a,c))==null,"Não mistura fontes de outros lotes");
        check(LibraryCore.featured(Arrays.asList(parsed.get(1),a,old))==old,"Destaque prioriza retomada HTTPS, exclui HTTP");
        check(LibraryCore.featured(Collections.singletonList(parsed.get(1)))==null,"Sem destaque de fonte HTTP");
        check(LibraryCore.shouldSavePosition(2000,20000,-1,true),"Parar cedo salva retomada");
        check(!LibraryCore.shouldSavePosition(2000,20000,-1,false),"Heartbeat não escreve prematuramente");
        check(LibraryCore.shouldSavePosition(8000,20000,2500,false),"Heartbeat salva intervalo significativo");
        check(!LibraryCore.shouldSavePosition(8000,20000,8000,true),"Evita gravação duplicada no ciclo de vida");
        check(!LibraryCore.shouldSavePosition(19900,20000,8000,true),"Não retoma conteúdo praticamente concluído");
        check(!LibraryCore.shouldSavePosition(2000,-1,-1,true),"Duração desconhecida não salva retomada");
        System.out.println("TOTAL "+checks+" testes aprovados.");
    }
}
