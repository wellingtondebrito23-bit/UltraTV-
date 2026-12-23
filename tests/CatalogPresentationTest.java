import br.com.ultratv.nativeapp.CatalogPresentation;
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
        System.out.println("TOTAL 7 testes CATALOG PRESENTATION PASS");
    }
}
