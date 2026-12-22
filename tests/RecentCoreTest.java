import br.com.ultratv.nativeapp.*;
import java.util.*;
public class RecentCoreTest {
  static int n;
  static void ok(boolean v,String label){if(!v)throw new AssertionError(label);System.out.println("PASS RECENT | "+label);n++;}
  static LibraryCore.Entry e(String name,String category,long time){LibraryCore.Entry e=new LibraryCore.Entry(name,"https://example.test/"+name,"QA",category,"auto","");e.lastPlayed=time;return e;}
  public static void main(String[] args) throws Exception{
    long now=1000000L;LibraryCore.Entry a=e("A","TV ao vivo",now-200),b=e("B","TV ao vivo",now-100),movie=e("C","Filmes",now),never=e("D","TV ao vivo",0),future=e("E","TV ao vivo",now+400000),sport=e("Sport","Esportes",now-300);sport.tvgId="qa";a.favorite=true;
    List<LibraryCore.Entry> rows=Arrays.asList(a,b,movie,never,future,sport);
    ok(RecentCore.channels(rows,null,now).equals(Arrays.asList(b,a,sport)),"Recentes ordenados por reprodução real, somente canais");
    ok(RecentCore.channels(rows,b,now).equals(Arrays.asList(a,sport)),"Último canal exclui atual");
    ok(RecentCore.favorites(rows).equals(Collections.singletonList(a)),"Somente favoritos ao vivo");
    ok(RecentCore.validTime(-1,now)==0&&RecentCore.validTime(now+400000,now)==0,"Tempos inválidos descartados");
    ArrayList<LibraryCore.Entry> many=new ArrayList<>();for(int i=0;i<100;i++)many.add(e("C"+i,"TV ao vivo",now-i));
    ok(RecentCore.channels(many,null,now).size()==30,"Histórico limitado na interface");
    ok(RecentCore.channels(Collections.emptyList(),null,now).isEmpty(),"Nenhum vazamento para perfil vazio");
    NativeSyncMerge.Plan merge=NativeSyncMerge.merge(Collections.singletonList(a),Collections.singletonList(e("X","TV ao vivo",0)),false);
    ok(merge.rows.get(0).lastPlayed==a.lastPlayed,"Mesclagem preserva histórico local");
    System.out.println("TOTAL RECENT "+n+" testes aprovados.");
  }
}