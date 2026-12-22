import br.com.ultratv.nativeapp.*;
import java.util.*;
public class MultiViewCoreTest{
    static int n;
    static void check(boolean v,String s){if(!v)throw new AssertionError(s);n++;System.out.println("PASS | "+s);}
    static LibraryCore.Entry e(String name,String url,String cat){return new LibraryCore.Entry(name,url,"",cat,"auto","qa");}
    public static void main(String[] args){
        LibraryCore.Entry a=e("A","https://example.test/a","TV ao vivo"),b=e("B","https://example.test/b","TV ao vivo"),c=e("C","http://example.test/c","TV ao vivo"),d=e("D","https://example.test/d","Filmes"),dup=e("Duplicado","https://example.test/a","TV ao vivo");
        List<LibraryCore.Entry> rows=Arrays.asList(a,b,c,d,dup);
        check(MultiViewCore.eligible(rows).size()==2,"Multitelas lista apenas canais HTTPS distintos");
        check(MultiViewCore.valid(a,b,rows),"Par de canais cadastrados aceito");
        check(!MultiViewCore.valid(a,a,rows)&&!MultiViewCore.valid(a,dup,rows),"Mesma origem não ocupa duas telas");
        check(!MultiViewCore.valid(a,c,rows),"HTTP não permitido no modo multitelas");
        check(!MultiViewCore.valid(a,d,rows),"Esta revisão não duplica reprodução VOD");
        check(!MultiViewCore.valid(a,b,Collections.singletonList(a)),"Fonte fora do perfil ativo rejeitada");
        System.out.println("TOTAL MULTIVIEW "+n+" testes aprovados.");
    }
}
