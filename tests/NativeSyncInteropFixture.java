import br.com.ultratv.nativeapp.*;
import java.util.*;
/** Manual disposable QA only. Never run with actual user records. */
public class NativeSyncInteropFixture{
    public static void main(String[] args)throws Exception{
        String code=NativeSyncCodec.newCode();
        LibraryCore.Entry e=new LibraryCore.Entry("Bancada fictícia","https://example.test/native-qa","QA","Filmes","file","qa","fixture");e.favorite=true;e.position=12345;
        byte[] payload=NativeSyncCodec.pack(Collections.singletonList(e));
        try(NativeSyncCodec.Material m=NativeSyncCodec.material(code)){
            NativeSyncCodec.Envelope env=NativeSyncCodec.seal(m,payload);
            System.out.println("{\"code\":\""+code+"\",\"id\":\""+m.id+"\",\"token\":\""+m.token+"\",\"iv\":\""+env.iv+"\",\"data\":\""+env.data+"\",\"plain\":\""+Base64.getUrlEncoder().withoutPadding().encodeToString(payload)+"\"}");
        }
    }
}
