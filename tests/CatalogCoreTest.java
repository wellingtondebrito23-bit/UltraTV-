import br.com.ultratv.nativeapp.*;
import java.util.*;
public final class CatalogCoreTest {
    private static int n;
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);System.out.println("PASS | "+label);n++;}
    static LibraryCore.Entry e(String name,String id,String group,String category,String batch){return new LibraryCore.Entry(name,"https://example.test/"+id,group,category,"auto",batch);}
    public static void main(String[] args){
        LibraryCore.Entry a=e("Série Árvore S01E01","a","Coleção","Séries","one"),b=e("Série Árvore 1x02","b","Coleção","Séries","one"),c=e("Série Árvore Temporada 2 Episódio 1","c","Coleção","Séries","one"),d=e("Série Árvore T01EP03","d","Coleção","Séries","one"),
            other=e("Série Árvore S01E02","e","Coleção","Séries","two"),unknown=e("Especial avulso","f","Coleção","Séries","one"),manual=e("Série Árvore S01E01","g","Coleção","Séries",""),different=e("Série Árvore S01E02","h","Outro","Séries","one"),film=e("Ação S01E02","i","Cinema","Filmes","one");
        List<LibraryCore.Entry> input=Arrays.asList(d,c,other,unknown,manual,a,b,different,film);
        CatalogIndex i=new CatalogIndex(input);
        check(i.search("Séries","arvore",null,true,false).size()==7,"Busca por acento e categoria, sem misturar filme");
        check(i.search("Séries","1x02","Coleção",true,false).equals(Collections.singletonList(b)),"Busca por episódio + grupo");
        check(i.groups("Séries").equals(Arrays.asList("Coleção","Outro")),"Grupos do catálogo organizados");
        b.favorite=true;check(i.search("Séries","",null,true,true).get(0)==b,"Favoritos refletidos sem reconstruir índice");
        c.position=12345;check(i.search("Continuar","",null,false,false).equals(Collections.singletonList(c)),"Progresso refletido sem recriar índice");
        SeriesCore.Catalog matched=i.seriesMatching(i.search("Séries","1x02",null,true,false));
        check(matched.series.size()==1&&matched.series.get(0).episodes.size()==4,"Busca de episódio abre a série completa da mesma origem");
        SeriesCore.Series series=matched.series.get(0);
        check(series.entries(1).equals(Arrays.asList(a,b,d))&&series.entries(2).equals(Collections.singletonList(c)),"Temporadas/episódios em ordem numérica");
        check(series.resume()==c,"Retomada prioriza episódio com progresso");
        check(SeriesCore.next(a,input)==b&&SeriesCore.next(b,input)==d,"Próximo episódio funciona em variantes de notação");
        check(SeriesCore.next(d,input)==null,"Não pula automaticamente para outra temporada");
        check(SeriesCore.parse(film)==null&&SeriesCore.parse(manual)==null,"Filmes e fonte sem lote não são agrupados automaticamente");
        check(i.seriesMatching(i.search("Séries","",null,true,false)).ungrouped.size()==2,"Títulos avulsos permanecem acessíveis");
        check(SeriesCore.next(a,Arrays.asList(a,b,e("Série Árvore S01E02","dup","Coleção","Séries","one")))==null,"Ambiguidade impede avanço");
        LibraryCore.Entry identical=e("Série Árvore S01E01","first-copy","Coleção","Séries","one");
        check(SeriesCore.organize(Arrays.asList(a,identical,b)).series.get(0).resume()==null,"Primeiro episódio ambíguo exige seleção explícita");
        a.position=5;b.position=10;check(SeriesCore.organize(Arrays.asList(a,b)).series.get(0).resume()==null,"Mais de uma retomada exige escolha");a.position=0;b.position=0;
        check(new CatalogIndex(Collections.singletonList(film)).search("Séries","",null,true,false).isEmpty(),"Novo índice de perfil não carrega catálogo anterior");
        List<LibraryCore.Entry> big=new ArrayList<>();
        for(int k=0;k<10000;k++)big.add(e("Conteúdo Sintético "+k,"fixture-"+k,"Grupo "+(k%20),"Filmes","qa"));
        long t=System.nanoTime();CatalogIndex all=new CatalogIndex(big);long build=System.nanoTime()-t;t=System.nanoTime();
        for(int k=0;k<50;k++)checkFast(all.search("Filmes","sintetico",null,true,true).size()==10000);
        check(true,"50 buscas em catálogo de 10 mil, índice reutilizado");
        System.out.println("Bancada catálogo: índice "+build/1000000+" ms; 50 consultas "+(System.nanoTime()-t)/1000000+" ms");
        System.out.println("TOTAL CATALOG "+n+" testes aprovados.");
    }
    private static void checkFast(boolean ok){if(!ok)throw new AssertionError("Busca 10k");}
}
