import br.com.ultratv.nativeapp.LibraryCore;
import java.util.*;
public class OfficialBrazilTest{
 public static void main(String[] args){
  String list="#EXTM3U\n#EXTINF:-1 group-title=\"Brasil\",Canal QA\nhttps://example.test/a.m3u8\n#EXTINF:-1 group-title=\"Música\",TV musical\nhttps://example.test/b\n#EXTINF:-1 group-title=\"Animes\",Anime QA\nhttps://example.test/c\n#EXTINF:-1 group-title=\"Desenhos\",Desenho QA\nhttps://example.test/d\n#EXTINF:-1 group-title=\"Filmes\",Cinema QA\nhttps://example.test/cinema\n#EXTINF:-1 group-title=\"Séries\",Series QA\nhttps://example.test/series\n#EXTINF:-1 group-title=\"Brasil\",Inseguro\nhttp://example.test/e\n#EXTINF:-1 group-title=\"Brasil\",Credencial\nhttps://alice:secret@example.test/f";
  List<LibraryCore.Entry> rows=LibraryCore.officialBrazil(list,LibraryCore.OFFICIAL_BR);
  if(rows.size()!=6)throw new AssertionError("HTTPS e credenciais");
  if(!rows.get(0).category.equals("TV ao vivo")||!rows.get(1).category.equals("TV ao vivo"))throw new AssertionError("Brasil/Música: TV por padrão");
  if(!rows.get(2).category.equals("Animes")||!rows.get(3).category.equals("Infantil"))throw new AssertionError("categorias");
  if(!rows.get(4).category.equals("TV ao vivo")||!rows.get(5).category.equals("TV ao vivo")||!LibraryCore.live(rows.get(4))||!LibraryCore.live(rows.get(5)))throw new AssertionError("canais temáticos não são VOD");
  if(!LibraryCore.officialProviderUrl(LibraryCore.OFFICIAL_BR)||!LibraryCore.officialProviderUrl("https://m3u.cl/v2/lista/br")||LibraryCore.officialProviderUrl("https://m3u.cl.example.test/BR.m3u")||LibraryCore.officialProviderUrl("http://m3u.cl/BR.m3u"))throw new AssertionError("redirecionamento");
  if(!LibraryCore.officialBrazil("#EXTM3U\n#EXT-X-TARGETDURATION:6\nhttps://example.test/seg.ts",LibraryCore.OFFICIAL_BR).isEmpty())throw new AssertionError("manifesto");
  if(LibraryCore.plan(rows,rows).duplicates!=6)throw new AssertionError("mesclagem idempotente");
  System.out.println("TOTAL OFFICIAL 7 testes aprovados.");
 }
}
