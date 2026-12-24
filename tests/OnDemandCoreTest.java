import br.com.ultratv.nativeapp.*;
import java.util.*;
public class OnDemandCoreTest {
 static int n;
 static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);System.out.println("PASS | "+name);n++;}
 static LibraryCore.Entry item(String name,String category,String batch,String id){return new LibraryCore.Entry(name,"https://example.test/"+name,"",category,"hls",batch,id);}
 public static void main(String[] args){
   LibraryCore.Entry film=item("film","Filmes","",""),series=item("series","Séries","",""),live=item("live","TV ao vivo","",""),sports=item("sports","Esportes","",""),sportLive=item("sportLive","Esportes","","id"),animeLive=item("animeLive","Animes","m3ucl-br",""),radio=item("radio","Rádios","m3ucl-br","");live.favorite=true;live.position=2500;
   List<LibraryCore.Entry> input=Arrays.asList(film,series,live,sports,sportLive,animeLive,radio);
   List<LibraryCore.Entry> visible=OnDemandCore.visible(input);
   check(visible.equals(Arrays.asList(film,series)),"Catálogo principal exclui TV, rádio e esportes");
   check(input.size()==7&&live.favorite&&live.position==2500,"Registros originais intactos");
   CatalogIndex index=new CatalogIndex(visible);
   check(index.search("Todos","live",null,false,false).isEmpty(),"Busca não exibe TV");
   check(index.search("Favoritos","",null,false,false).isEmpty(),"Favoritos não exibem TV");
   check(index.search("Continuar","",null,false,false).isEmpty(),"Continuar não exibe TV");
   check(index.search("Esportes","",null,false,false).isEmpty(),"Esportes mesmo sob demanda ficam ocultos");
   check(OnDemandCore.tab("TV ao vivo").equals("Início")&&OnDemandCore.tab("Agenda").equals("Início")&&OnDemandCore.tab("Rádios").equals("Início")&&OnDemandCore.tab("Esportes").equals("Início"),"Rotas legadas retornam ao início");
   check(OnDemandCore.tab("Séries").equals("Séries")&&OnDemandCore.tab("Todos").equals("Todos"),"Categorias restantes");
   check(!OpenCatalog.landscape(sports)&&!OpenCatalog.landscape(sportLive),"Esportes não são categoria de vídeo principal");
   check(!OnDemandCore.allowed(null)&&!OnDemandCore.allowed(live)&&!OnDemandCore.allowed(radio)&&!OnDemandCore.allowed(sports),"Bloqueio direto de TV e rádio");
   film.position=1000;film.lastPlayed=10;series.lastPlayed=20;radio.position=1200;radio.favorite=true;radio.lastPlayed=30;sports.favorite=true;sports.position=15000;sports.lastPlayed=10000;
   check(OnDemandCore.resume(input,8).equals(Collections.singletonList(film)),"Retomar apenas vídeo, sem rádio ou canal");
   check(OnDemandCore.recent(input,8).equals(Collections.singletonList(series)),"Histórico sem repetição do andamento");
   check(OnDemandCore.suggested(input,8).isEmpty(),"Sugestões sem histórico, TV ou rádio");
   check(OnDemandCore.resume(input,0).isEmpty()&&OnDemandCore.suggested(input,0).isEmpty(),"Limites das prateleiras");
   LibraryCore.Entry ep1=item("Cinema S01E01","Séries","batch",""),ep2=item("Cinema S01E02","Séries","batch","");
   check(OnDemandCore.suggested(Arrays.asList(ep1,ep2),8).size()==1,"Uma sugestão por série");
   ep1.position=1200;check(OnDemandCore.suggested(Arrays.asList(ep1,ep2),8).isEmpty(),"Série em andamento não repetida em sugestões");
   check(OnDemandCore.visible(input).size()==2&&input.size()==7&&radio.favorite,"Dados ocultos continuam preservados");
   LibraryCore.Entry dm1=item("Dorama QA S01E01","Doramas","dm",""),dm2=item("Dorama QA S01E02","Doramas","dm",""),same=item("Dorama QA S01E01","Séries","dm","");
   check(OnDemandCore.tab("Doramas").equals("Doramas")&&OnDemandCore.allowed(dm1)&&OpenCatalog.landscape(dm1),"Doramas principal, player de vídeo em paisagem");
   check(LibraryCore.category("Séries | Doramas","QA S01E01").equals("Doramas")&&LibraryCore.category("K-Drama","QA").equals("Doramas"),"Classificação explícita de doramas");
   check(LibraryCore.category("Esportes VOD","QA").equals("Esportes"),"Esportes VOD não viram filmes");
   check(SeriesCore.next(dm1,Arrays.asList(dm1,dm2,same))==dm2&&SeriesCore.organize(Arrays.asList(dm1,dm2,same)).series.size()==2,"Temporadas isoladas entre séries e doramas");
   check(new CatalogIndex(Arrays.asList(dm1,dm2,same)).seriesMatching(Arrays.asList(dm1,dm2)).series.get(0).episodes.size()==2,"Índice de doramas agrupa episódios");
   dm1.position=3000;check(OnDemandCore.progress(dm1)==-1,"Duração desconhecida não inventa porcentagem");dm1.lastDuration=10000;check(OnDemandCore.progress(dm1)==30,"Progresso por duração real");
   check(OnDemandCore.featured(Arrays.asList(sportLive,radio,sports,dm2))==dm2,"Destaque inclui somente catálogo permitido");
   System.out.println("TOTAL "+n+" testes ONDEMAND PASS");
 }
}
