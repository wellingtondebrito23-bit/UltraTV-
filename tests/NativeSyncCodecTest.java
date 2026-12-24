import br.com.ultratv.nativeapp.*;
import java.util.*;
public class NativeSyncCodecTest {
    static int checks;
    static void check(boolean v,String s){if(!v)throw new AssertionError(s);checks++;System.out.println("PASS | "+s);}
    interface Op{void run()throws Exception;}
    static void fails(Op r,String s)throws Exception{try{r.run();throw new AssertionError(s);}catch(Exception e){check(true,s);}}
    public static void main(String[] args)throws Exception{
        String code=NativeSyncCodec.newCode();LibraryCore.Entry e=new LibraryCore.Entry("QA","https://example.test/synthetic","Teste","Filmes","file","qa","qa-id");e.favorite=true;e.position=42000;
        LibraryCore.Entry dorama=new LibraryCore.Entry("Dorama QA","https://example.test/dorama","Doramas","Doramas","file","qa");
        check(NativeSyncCodec.unpack(NativeSyncCodec.pack(Collections.singletonList(dorama))).get(0).category.equals("Doramas"),"Categoria Doramas na sincronização");
        byte[] payload=NativeSyncCodec.pack(Collections.singletonList(e));
        try(NativeSyncCodec.Material m=NativeSyncCodec.material(code);NativeSyncCodec.Material second=NativeSyncCodec.material(code)){
            check(code.length()==43&&m.id.equals(second.id)&&m.token.equals(second.token)&&!m.id.equals(m.token),"Código aleatório e domínios de autenticação separados");
            NativeSyncCodec.Envelope envelope=NativeSyncCodec.seal(m,payload),random=NativeSyncCodec.seal(m,payload);
            check(!envelope.iv.equals(random.iv)&&!envelope.data.equals(random.data),"IVs independentes");
            LibraryCore.Entry r=NativeSyncCodec.unpack(NativeSyncCodec.open(second,envelope)).get(0);
            check(r.url.equals(e.url)&&r.favorite&&r.position==42000&&r.tvgId.equals("qa-id"),"Transferência cifrada entre clientes preserva metadados");
            byte[] altered=Base64.getUrlDecoder().decode(envelope.data);altered[altered.length-1]^=1;
            fails(()->NativeSyncCodec.open(m,new NativeSyncCodec.Envelope(1,envelope.iv,Base64.getUrlEncoder().withoutPadding().encodeToString(altered))),"Adulteração detectada");
            fails(()->NativeSyncCodec.open(m,new NativeSyncCodec.Envelope(2,envelope.iv,envelope.data)),"Versão desconhecida bloqueada");
            try(NativeSyncCodec.Material wrong=NativeSyncCodec.material(NativeSyncCodec.newCode())){fails(()->NativeSyncCodec.open(wrong,envelope),"Código incorreto não decripta");}
            fails(()->NativeSyncCodec.seal(m,new byte[NativeSyncCodec.MAX_PLAIN+1]),"Limite de 1 MB antes de cifrar");
            check(NativeSyncCodec.expectedRevision(0,null)==0&&NativeSyncCodec.expectedRevision(3,3L)==3,"Revisões de criação e atualização explícitas");
            fails(()->NativeSyncCodec.expectedRevision(3,2L),"Revisão antiga não sobrescreve");
            fails(()->NativeSyncCodec.expectedRevision(3,null),"Revisão nunca recebida não sobrescreve");
        }
        fails(()->NativeSyncCodec.material(code+"="),"Código não canônico recusado");
        fails(()->NativeSyncCodec.unpack(Arrays.copyOf(payload,payload.length-1)),"Payload truncado recusado");
        fails(()->NativeSyncCodec.pack(Arrays.asList(e,e)),"Fontes duplicadas recusadas");
        check(NativeSyncCodec.unpack(NativeSyncCodec.pack(Collections.emptyList())).isEmpty(),"Biblioteca vazia transferível");
        System.out.println("TOTAL SYNC "+checks+" testes aprovados.");
    }
}
