import br.com.ultratv.nativeapp.*;
import java.util.*;
public class CatalogPresentationTest {
    private static void eq(String expected,String actual){if(!expected.equals(actual))throw new AssertionError(expected+" != "+actual);}
    public static void main(String[] args){
        eq("Desenhos",CatalogPresentation.category("Infantil"));
        eq("Minha lista",CatalogPresentation.category("Favoritos"));
        eq("Canais ao vivo",CatalogPresentation.category("TV ao vivo"));
        eq("0 canais",CatalogPresentation.count(0,"canal","canais"));
        eq("1 título",CatalogPresentation.count(1,"título","títulos"));
        eq("2 títulos",CatalogPresentation.count(2,"título","títulos"));
        eq("Caminandes\n1 temp. · 2 ep.",CatalogPresentation.seriesLabel("Caminandes",1,2));
        List<LibraryCore.Entry> rows=OpenCatalog.entries();
        // Grouping is presentation only, same object references and same total.
        List<LibraryCore.Entry> movies=new ArrayList<>();for(LibraryCore.Entry e:rows)if(e.category.equals("Filmes"))movies.add(e);
        Map<String,List<LibraryCore.Entry>> sections=CatalogPresentation.posterSections(movies,true);
        if(sections.size()!=2)throw new AssertionError("expected two metadata groups "+sections.keySet());
        if(sections.values().stream().mapToInt(List::size).sum()!=movies.size())throw new AssertionError("duplicate or missing title");
        if(CatalogPresentation.posterSections(movies,false).size()!=1)throw new AssertionError("filtered view");
        eq("Animação",CatalogPresentation.sectionLabel(movies.get(0)));
        LibraryCore.Entry a=new LibraryCore.Entry("A","https://example.test/a","A","TV ao vivo","auto",""),b=new LibraryCore.Entry("B","https://example.test/b","B","TV ao vivo","auto","");
        if(MultiViewCore.hasPair(Arrays.asList(a,a)))throw new AssertionError("duplicate source");
        if(!MultiViewCore.hasPair(Arrays.asList(a,b)))throw new AssertionError("distinct sources");
        System.out.println("TOTAL 13 testes CATALOG PRESENTATION PASS");
    }
}
