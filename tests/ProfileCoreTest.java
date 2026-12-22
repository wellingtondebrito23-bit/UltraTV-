import br.com.ultratv.nativeapp.*;
import java.util.*;

public class ProfileCoreTest {
    static int checks;
    static void check(boolean value,String label){if(!value)throw new AssertionError(label);checks++;System.out.println("PASS | "+label);}
    interface Op{void run()throws Exception;}
    static void reject(Op op,String label)throws Exception{try{op.run();throw new AssertionError(label);}catch(Exception ex){check(true,label);}}
    public static void main(String[] args)throws Exception{
        ProfileCore.State initial=ProfileCore.initial();
        check(initial.isOwner()&&!initial.hasPin()&&initial.profiles.size()==1,"Perfil principal por padrão");
        reject(()->ProfileCore.add(initial,"Criança",true,false),"Perfil restrito exige PIN");
        check(!ProfileCore.validPin("123456".toCharArray())&&!ProfileCore.validPin("000000".toCharArray())&&!ProfileCore.validPin("abc123".toCharArray()),"PIN simples ou inválido rejeitado");
        char[] pin="629405".toCharArray();ProfileCore.State secured=ProfileCore.setPin(initial,pin,false);
        check(secured.hasPin(),"PIN configurado com derivação criptográfica");
        reject(()->ProfileCore.setPin(secured,"836294".toCharArray(),false),"PIN existente não pode ser redefinido sem confirmação");
        reject(()->ProfileCore.add(secured,"Criança",true,false),"Criação protegida de perfil");
        ProfileCore.State family=ProfileCore.add(secured,"Criança",true,true);String child=family.profiles.get(1).id;
        ProfileCore.State selected=ProfileCore.activate(family,child,false);
        check(selected.restricted()&&!ProfileCore.mayManageSources(selected),"Modo restrito bloqueia administração de fontes");
        reject(()->ProfileCore.activate(selected,ProfileCore.OWNER,false),"Saída do perfil restrito exige PIN");
        reject(()->ProfileCore.add(selected,"Outro",false,true),"Perfil restrito não consegue criar perfil");
        ProfileCore.Auth wrong=ProfileCore.authenticate(selected,"943081".toCharArray(),1000);
        check(!wrong.allowed&&wrong.state.failures==1,"PIN incorreto rejeitado");
        wrong=ProfileCore.authenticate(wrong.state,"943081".toCharArray(),1001);
        wrong=ProfileCore.authenticate(wrong.state,"943081".toCharArray(),1002);
        check(wrong.remainingMillis==30000&&wrong.state.failures==3,"Bloqueio progressivo após três erros");
        ProfileCore.State persisted=ProfileCore.decode(ProfileCore.encode(wrong.state));
        check(persisted.restricted()&&persisted.failures==3&&persisted.blockedUntil==31002,"Bloqueio e seleção sobrevivem à reinicialização");
        check(!ProfileCore.authenticate(persisted,pin,2000).allowed,"Mesmo PIN correto aguarda bloqueio");
        ProfileCore.Auth right=ProfileCore.authenticate(persisted,pin,31003);
        check(right.allowed&&right.state.failures==0&&ProfileCore.activate(right.state,ProfileCore.OWNER,true).isOwner(),"PIN correto libera a troca após espera");
        reject(()->ProfileCore.add(family,"crianca",false,true),"Nome duplicado por acento rejeitado");
        byte[] encoded=ProfileCore.encode(family);
        check(!new String(encoded,java.nio.charset.StandardCharsets.ISO_8859_1).contains("629405"),"PIN em texto não está nos metadados");
        reject(()->ProfileCore.decode(Arrays.copyOf(encoded,encoded.length-1)),"Metadados truncados recusados");
        LibraryCore.Entry a=new LibraryCore.Entry("A","https://example.test/a","","TV ao vivo","auto","qa");
        LibraryCore.Entry b=new LibraryCore.Entry("B","https://example.test/b","","Filmes","file","qa");
        LibraryCore.Entry c=new LibraryCore.Entry("C","http://example.test/c","","TV ao vivo","auto","qa");a.favorite=true;a.position=12000;
        LibraryCore.Entry old=new LibraryCore.Entry("A",a.url,"","TV ao vivo","auto","qa");old.position=5000;
        List<LibraryCore.Entry> approved=ProfileCore.approvedSources(Arrays.asList(a,b,c),Collections.singletonList(old),new HashSet<>(Arrays.asList(a.url,c.url)));
        check(approved.size()==1&&approved.get(0).url.equals(a.url),"Apenas fontes expressamente escolhidas e HTTPS");
        check(!approved.get(0).favorite&&approved.get(0).position==5000&&a.favorite&&a.position==12000,"Favoritos e retomada do perfil não vazam do responsável");
        System.out.println("TOTAL PROFILE "+checks+" testes aprovados.");Arrays.fill(pin,'\0');
    }
}
