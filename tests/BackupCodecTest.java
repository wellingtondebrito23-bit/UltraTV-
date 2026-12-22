import br.com.ultratv.nativeapp.*;
import br.com.ultratv.nativeapp.LibraryCore.Entry;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

public class BackupCodecTest{
    static int checks=0;
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);checks++;System.out.println("PASS | "+label);}
    interface Operation{void run()throws Exception;}
    static void rejects(Operation r,String label)throws Exception{try{r.run();throw new AssertionError(label);}catch(IOException|java.security.GeneralSecurityException|IllegalArgumentException e){check(true,label);}}
    public static void main(String[] args)throws Exception{
        char[] pass="Frase de teste 123456".toCharArray();
        Entry e=new Entry("Ação","https://example.test/midia?code=fixture","Cinema","Filmes","file","lote");e.favorite=true;e.position=88500;
        List<Entry> rows=Collections.singletonList(e);
        byte[] a=BackupCodec.seal(rows,pass),b=BackupCodec.seal(rows,pass);
        check(!Arrays.equals(a,b),"Salt e IV aleatórios");
        check(!new String(a,StandardCharsets.ISO_8859_1).contains("example.test"),"URL não exposta no arquivo cifrado");
        Entry r=BackupCodec.open(a,pass).get(0);
        check(r.name.equals(e.name)&&r.url.equals(e.url)&&r.group.equals(e.group)&&r.batch.equals(e.batch)&&r.category.equals(e.category)&&r.format.equals(e.format),"Backup preserva metadados");
        check(r.favorite&&r.position==88500,"Backup preserva favoritos e progresso");
        rejects(()->BackupCodec.open(a,"Frase de teste errada".toCharArray()),"Senha incorreta rejeitada");
        byte[] tamper=a.clone();tamper[tamper.length-1]^=1;
        rejects(()->BackupCodec.open(tamper,pass),"Arquivo adulterado rejeitado");
        byte[] header=a.clone();header[0]^=1;
        rejects(()->BackupCodec.open(header,pass),"Cabeçalho desconhecido rejeitado");
        rejects(()->BackupCodec.open(Arrays.copyOf(a,a.length-4),pass),"Arquivo truncado rejeitado");
        rejects(()->BackupCodec.seal(rows,"curta".toCharArray()),"Frase curta rejeitada");
        rejects(()->BackupCodec.seal(rows,"            ".toCharArray()),"Frase vazia rejeitada");
        rejects(()->BackupCodec.seal(Collections.singletonList(new Entry("Unsafe","file:///private","g","Filmes","file","x")),pass),"Backup não aceita URL de arquivo local");
        rejects(()->BackupCodec.open(BackupCodec.seal(Arrays.asList(e,e),pass),pass),"Duplicata de origem rejeitada");
        check(BackupCodec.open(BackupCodec.seal(Collections.emptyList(),pass),pass).isEmpty(),"Biblioteca vazia");
        LibraryCore.Plan plan=LibraryCore.plan(rows,Arrays.asList(r,new Entry("Novo","https://example.test/novo","g","Filmes","file","x")));
        check(plan.fresh.size()==1&&plan.duplicates==1&&e.favorite&&e.position==88500,"Importação preserva registro existente");
        check(Arrays.equals(a,BackupCodec.read(new ByteArrayInputStream(a))),"Leitura de arquivo cifrado");
        System.out.println("TOTAL BACKUP "+checks+" testes aprovados.");
        Arrays.fill(pass,'\0');
    }
}
