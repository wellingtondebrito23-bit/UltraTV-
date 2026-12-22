import br.com.ultratv.nativeapp.*;
import java.io.*;
import java.util.*;
public class ArtworkCoreTest {
    private static int n;
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);n++;System.out.println("PASS | "+label);}
    private static LibraryCore.Entry e(String name,String url,String batch){return new LibraryCore.Entry(name,url,"Coleção","Séries","auto",batch);}
    private static final byte[] MARKERS={(byte)255,(byte)216,1,2,3,4,(byte)255,(byte)217};
    public static void main(String[] args)throws Exception{
        ArtworkCore.Record r=new ArtworkCore.Record("  Texto sintético\nDescrição\u0000  ",MARKERS);
        ArtworkCore.Record read=ArtworkCore.decode(ArtworkCore.encode(r));
        check(read.synopsis.equals("Texto sintético\nDescrição")&&Arrays.equals(read.poster(),MARKERS),"Sinopse e capa local: round-trip");
        byte[] copy=read.poster();copy[0]=0;check(read.poster()[0]==(byte)255,"Capa encapsulada sem mutação externa");
        check(ArtworkCore.empty().empty()&&new ArtworkCore.Record("Texto",null).hasPoster()==false,"Metadados opcionais");
        LibraryCore.Entry a=e("Série QA S01E01","https://example.test/a","origin"),b=e("Série QA 1x02","https://example.test/b","origin"),c=e("Série QA S01E01","https://example.test/c","other");
        String key=ArtworkCore.entry(a);
        check(ArtworkCore.validKey(key)&&!key.contains("example")&&key.length()==64,"Identificador de arquivo é hash, não URL");
        check(key.equals(ArtworkCore.entry(b))&&!key.equals(ArtworkCore.entry(c)),"Episódios de uma série compartilham capa só na mesma origem");
        check(!ArtworkCore.entry(e("Avulso","https://example.test/a","")).equals(ArtworkCore.entry(e("Avulso","https://example.test/b",""))),"Fontes avulsas isoladas");
        try{new ArtworkCore.Record("x".repeat(1501),null);throw new AssertionError();}catch(IOException expected){check(true,"Limite de texto");}
        try{new ArtworkCore.Record("",new byte[ArtworkCore.MAX_POSTER+1]);throw new AssertionError();}catch(IOException expected){check(true,"Limite de capa");}
        try{new ArtworkCore.Record("",new byte[]{1,2,3});throw new AssertionError();}catch(IOException expected){check(true,"Rejeita dados sem marcadores JPEG");}
        byte[] encoded=ArtworkCore.encode(r);encoded[3]=2;
        try{ArtworkCore.decode(encoded);throw new AssertionError();}catch(IOException expected){check(true,"Versão desconhecida rejeitada");}
        encoded=ArtworkCore.encode(r);
        try{ArtworkCore.decode(Arrays.copyOf(encoded,encoded.length+1));throw new AssertionError();}catch(IOException expected){check(true,"Dados excedentes rejeitados");}
        try{ArtworkCore.decode(Arrays.copyOf(encoded,encoded.length-1));throw new AssertionError();}catch(IOException expected){check(true,"Dados truncados rejeitados");}
        check(!ArtworkCore.validKey("../unsafe")&&!ArtworkCore.validKey("https://example.test"),"Rejeita caminhos arbitrários");
        System.out.println("TOTAL ARTWORK "+n+" testes aprovados.");
    }
}
