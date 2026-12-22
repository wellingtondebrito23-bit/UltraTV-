import br.com.ultratv.nativeapp.*;
import java.util.*;
import java.io.*;
public class AgendaCoreTest {
    static int checks;
    static void check(boolean v,String s){if(!v)throw new AssertionError(s);checks++;System.out.println("PASS | "+s);}
    static LibraryCore.Entry e(String name,String id,String cat,String path){return new LibraryCore.Entry(name,"https://example.test/"+path,cat,cat,"auto","qa",id);}
    public static void main(String[] a)throws Exception{
        long now=GuideCore.timestamp("20261222203000");
        String xml="<tv><programme channel='sport' start='20261222200000' stop='20261222210000'><title>Jogo de teste</title></programme>"
            +"<programme channel='sport' start='20261222210000' stop='20261222220000'><title>Esporte amanhã</title></programme>"
            +"<programme channel='news' start='20261222203000' stop='20261222230000'><title>Notícias</title></programme>"
            +"<programme channel='unknown' start='20261222203000' stop='20261222230000'><title>Não autorizado</title></programme>"
            +"<programme channel='sport' start='20261224200000' stop='20261224210000'><title>Fora de 24h</title></programme></tv>";
        GuideCore.Guide guide=GuideCore.parse(new ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        LibraryCore.Entry sport=e("Esporte HD","sport","Esportes","hd"),sd=e("Esporte SD","sport","Esportes","sd"),news=e("Notícias","news","TV ao vivo","news"),movie=e("Filme","unknown","Filmes","movie");sd.favorite=true;
        List<LibraryCore.Entry> rows=Arrays.asList(sport,sd,news,movie);
        List<AgendaCore.Event> all=AgendaCore.list(rows,guide,now,"Todos","");
        check(all.size()==3&&all.get(0).programme.title.equals("Jogo de teste"),"Agenda cronológica de 24 horas");
        check(all.get(0).channel==sd,"Duplicata de canal utiliza variante favoritada");
        check(AgendaCore.list(rows,guide,now,"Esportes","").size()==2,"Filtro esportivo baseado em categoria declarada");
        check(AgendaCore.list(rows,guide,now,"Agora","").size()==2&&all.get(0).active(now),"Programação em andamento");
        check(AgendaCore.list(rows,guide,now,"Todos","noticias").size()==1,"Busca tolerante a acentos");
        check(AgendaCore.list(Collections.singletonList(movie),guide,now,"Todos","").isEmpty(),"Não transforma filmes ou canais alheios em eventos");
        check(AgendaCore.list(rows,GuideCore.empty(),now,"Todos","").isEmpty(),"Sem guia, sem eventos inventados");
        check(AgendaCore.list(rows,guide,now,"Todos","não autorizado").isEmpty(),"Canal não cadastrado jamais aparece");
        String overlap="<tv><programme channel='sport' start='20261222200000' stop='20261222210000'><title>Um</title></programme><programme channel='sport' start='20261222201500' stop='20261222220000'><title>Dois</title></programme></tv>";
        GuideCore.Guide ambiguous=GuideCore.parse(new ByteArrayInputStream(overlap.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        check(AgendaCore.list(rows,ambiguous,now,"Agora","").isEmpty(),"Sobreposição ambígua não recebe selo Agora");
        System.out.println("TOTAL AGENDA "+checks+" testes aprovados.");
    }
}
