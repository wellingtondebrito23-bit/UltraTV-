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
   check(visible.equals(Arrays.asList(film,series,sports,radio)),"Somente fontes não classificadas TV ao vivo");
   check(input.size()==7&&live.favorite&&live.position==2500,"Registros originais intactos");
   CatalogIndex index=new CatalogIndex(visible);
   check(index.search("Todos","live",null,false,false).isEmpty(),"Busca não exibe TV");
   check(index.search("Favoritos","",null,false,false).isEmpty(),"Favoritos não exibem TV");
   check(index.search("Continuar","",null,false,false).isEmpty(),"Continuar não exibe TV");
   check(index.search("Esportes","",null,false,false).equals(Collections.singletonList(sports)),"Esportes sob demanda permanece");
   check(OnDemandCore.tab("TV ao vivo").equals("Filmes")&&OnDemandCore.tab("Agenda").equals("Filmes"),"Rotas legadas retornam ao início");
   check(OnDemandCore.tab("Séries").equals("Séries")&&OnDemandCore.tab("Todos").equals("Todos"),"Categorias restantes");
   check(OpenCatalog.landscape(sports)&&!OpenCatalog.landscape(sportLive),"Esportes VOD em paisagem");
   check(!OnDemandCore.allowed(null)&&!OnDemandCore.allowed(live),"Bloqueio direto de TV");
   System.out.println("TOTAL "+n+" testes ONDEMAND PASS");
 }
}
