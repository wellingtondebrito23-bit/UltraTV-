import br.com.ultratv.nativeapp.*;
import java.util.*;
public class ChannelGroupCoreTest{
 static LibraryCore.Entry e(String name,String path,String batch,String id,String cat,String group){return new LibraryCore.Entry(name,"https://example.test/"+path+"?secret=hidden",group,cat,"hls",batch,id);}
 static void ok(boolean v){if(!v)throw new AssertionError();}
 public static void main(String[] args){
  LibraryCore.Entry a=e("Canal Á","a","provider","channel","TV ao vivo","Notícias"),b=e("Canal A","b","provider","channel","TV ao vivo","Noticias");
  LibraryCore.Entry differentId=e("Canal A","c","provider","other","TV ao vivo","Noticias"),differentBatch=e("Canal A","d","another","channel","TV ao vivo","Noticias"),differentGroup=e("Canal A","e","provider","channel","TV ao vivo","Esportes"),otherName=e("Canal B","f","provider","channel","TV ao vivo","Noticias"),otherCategory=e("Canal A","g","provider","channel","Esportes","Noticias");
  LibraryCore.Entry unmarked=e("Canal A","h","provider","","TV ao vivo","Noticias"),manual=e("Canal A","i","","channel","TV ao vivo","Noticias"),vod=e("Canal A","j","provider","channel","Filmes","Noticias");
  List<LibraryCore.Entry> rows=Arrays.asList(a,b,differentId,differentBatch,differentGroup,otherName,otherCategory,unmarked,manual,vod);
  List<ChannelGroupCore.Group> grouped=ChannelGroupCore.group(rows);
  ok(grouped.size()==9);ok(grouped.get(0).sources.equals(Arrays.asList(a,b)));
  ok(grouped.get(0).representative(b)==b);ok(grouped.get(0).representative(vod)==a);
  ok(ChannelGroupCore.alternatives(rows,a).equals(Arrays.asList(a,b)));ok(ChannelGroupCore.alternatives(rows,unmarked).isEmpty());
  ok(ChannelGroupCore.alternatives(rows,manual).isEmpty());ok(ChannelGroupCore.alternatives(rows,vod).isEmpty());
  ok(ChannelGroupCore.label(a,0).equals("Fonte 1 • example.test • HTTPS"));
  a.favorite=true;a.position=42;ok(ChannelGroupCore.group(rows).get(0).first.favorite&&a.position==42&&rows.size()==10);
  long now=1000000000L,period=OfficialRefreshCore.INTERVAL_MS;
  ok(OfficialRefreshCore.due(true,0,now,true,true,false,true));
  ok(!OfficialRefreshCore.due(false,0,now,true,true,false,true));
  ok(!OfficialRefreshCore.due(true,0,now,false,true,false,true));
  ok(!OfficialRefreshCore.due(true,0,now,true,false,false,true));
  ok(!OfficialRefreshCore.due(true,0,now,true,true,true,true));
  ok(!OfficialRefreshCore.due(true,0,now,true,true,false,false));
  ok(!OfficialRefreshCore.due(true,now-period+1,now,true,true,false,true));
  ok(OfficialRefreshCore.due(true,now-period,now,true,true,false,true));
  ok(!OfficialRefreshCore.due(true,now+1000,now,true,true,false,true));
  ok(OfficialRefreshCore.due(true,now+600000,now,true,true,false,true));
  System.out.println("TOTAL 20 testes CHANNEL GROUP / REFRESH PASS");
 }
}
