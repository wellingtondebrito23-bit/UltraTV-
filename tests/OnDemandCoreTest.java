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
   check(visible.equals(Arrays.asList(film,series,sports)),"Somente fontes de vídeo não classificadas TV ou rádio");
   check(input.size()==7&&live.favorite&&live.position==2500,"Registros originais intactos");
   CatalogIndex index=new CatalogIndex(visible);
   check(index.search("Todos","live",null,false,false).isEmpty(),"Busca não exibe TV");
   check(index.search("Favoritos","",null,false,false).isEmpty(),"Favoritos não exibem TV");
   check(index.search("Continuar","",null,false,false).isEmpty(),"Continuar não exibe TV");
   check(index.search("Esportes","",null,false,false).equals(Collections.singletonList(sports)),"Esportes sob demanda permanece");
   check(OnDemandCore.tab("TV ao vivo").equals("Início")&&OnDemandCore.tab("Agenda").equals("Início")&&OnDemandCore.tab("Rádios").equals("Início"),"Rotas legadas retornam ao início");
   check(OnDemandCore.tab("Séries").equals("Séries")&&OnDemandCore.tab("Todos").equals("Todos"),"Categorias restantes");
   check(OpenCatalog.landscape(sports)&&!OpenCatalog.landscape(sportLive),"Esportes VOD em paisagem");
   check(!OnDemandCore.allowed(null)&&!OnDemandCore.allowed(live)&&!OnDemandCore.allowed(radio),"Bloqueio direto de TV e rádio");
   film.position=1000;film.lastPlayed=10;series.lastPlayed=20;radio.position=1200;radio.favorite=true;radio.lastPlayed=30;sports.favorite=true;
   check(OnDemandCore.resume(input,8).equals(Collections.singletonList(film)),"Retomar apenas vídeo, sem rádio ou canal");
   check(OnDemandCore.recent(input,8).equals(Collections.singletonList(series)),"Histórico sem repetição do andamento");
   check(OnDemandCore.suggested(input,8).equals(Collections.singletonList(sports)),"Sugestões sem histórico, TV ou rádio");
   check(OnDemandCore.resume(input,0).isEmpty()&&OnDemandCore.suggested(input,0).isEmpty(),"Limites das prateleiras");
   LibraryCore.Entry ep1=item("Cinema S01E01","Séries","batch",""),ep2=item("Cinema S01E02","Séries","batch","");
   check(OnDemandCore.suggested(Arrays.asList(ep1,ep2),8).size()==1,"Uma sugestão por série");
   ep1.position=1200;check(OnDemandCore.suggested(Arrays.asList(ep1,ep2),8).isEmpty(),"Série em andamento não repetida em sugestões");
   check(OnDemandCore.visible(input).size()==3&&input.size()==7&&radio.favorite,"Dados ocultos continuam preservados");
   System.out.println("TOTAL "+n+" testes ONDEMAND PASS");
 }
}
