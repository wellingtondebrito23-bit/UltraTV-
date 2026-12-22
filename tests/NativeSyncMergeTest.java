import br.com.ultratv.nativeapp.*;
import java.util.*;
public class NativeSyncMergeTest{
 static int n;static void check(boolean v,String label){if(!v)throw new AssertionError(label);n++;System.out.println("PASS | "+label);}
 public static void main(String[] args)throws Exception{
  LibraryCore.Entry local=new LibraryCore.Entry("Nome local","https://example.test/a","Local","Filmes","file","local");local.favorite=true;local.position=20;
  LibraryCore.Entry remote=new LibraryCore.Entry("Nome remoto","https://example.test/a","Remoto","Filmes","file","remote");remote.position=50;
  LibraryCore.Entry added=new LibraryCore.Entry("Outra fonte","http://example.test/b","Remote","TV ao vivo","auto","remote");added.favorite=true;
  NativeSyncMerge.Plan p=NativeSyncMerge.merge(Collections.singletonList(local),Arrays.asList(remote,added),false);
  check(p.added==1&&p.duplicates==1&&p.http==1&&p.rows.size()==2,"Mesclagem aditiva com duplicatas e HTTP contabilizados");
  check(p.rows.get(0).favorite&&p.rows.get(0).position==20&&p.rows.get(0).name.equals("Nome local"),"Preserva todos os dados locais por padrão");
  p=NativeSyncMerge.merge(Collections.singletonList(local),Arrays.asList(remote,added),true);
  check(p.changed==1&&!p.rows.get(0).favorite&&p.rows.get(0).position==50&&p.rows.get(0).name.equals("Nome local"),"Estado remoto somente por opção, metadados locais preservados");
  check(local.favorite&&local.position==20,"Não modifica os objetos da biblioteca anterior");
  check(NativeSyncMerge.merge(Collections.singletonList(local),Collections.emptyList(),true).rows.size()==1,"Cofre vazio nunca apaga biblioteca");
  check("https://example.test".equals(NativeSyncHttp.origin("HTTPS://Example.test:443/")),"Origem HTTPS normalizada");
  check(NativeSyncHttp.origin("http://example.test")==null&&NativeSyncHttp.origin("https://u:p@example.test")==null,"HTTP e credenciais na URL rejeitados");
  check(NativeSyncHttp.origin("https://example.test/path")==null&&NativeSyncHttp.origin("https://example.test?key=x")==null&&NativeSyncHttp.origin("https://example.test/#x")==null,"Caminho, parâmetros e fragmentos rejeitados");
  System.out.println("TOTAL SYNCMERGE "+n+" testes aprovados.");
 }
}
