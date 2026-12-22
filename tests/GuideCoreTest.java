import br.com.ultratv.nativeapp.*;
import br.com.ultratv.nativeapp.LibraryCore.Entry;
import java.io.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;
import java.nio.charset.StandardCharsets;

public class GuideCoreTest {
    static int checks=0;
    static void check(boolean valid,String label){if(!valid)throw new AssertionError(label);checks++;System.out.println("PASS | "+label);}
    interface Action {void run()throws Exception;}
    static void rejects(Action a,String label)throws Exception{
        try{a.run();throw new AssertionError(label);}catch(Exception e){check(true,label);}
    }
    static GuideCore.Guide load(String s)throws Exception{return GuideCore.parse(new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8)));}
    static Entry entry(String name,String id,String group,String cat){return new Entry(name,"https://example.test/"+Integer.toHexString(name.hashCode()),group,cat,"auto","qa",id);}
    static final String XML="<?xml version=\"1.0\" encoding=\"UTF-8\"?><!DOCTYPE tv SYSTEM \"xmltv.dtd\"><tv>"
        +"<channel id=\"a\"><display-name>Canal Á</display-name><display-name>Comum</display-name></channel>"
        +"<channel id=\"b\"><display-name>Comum</display-name></channel>"
        +"<programme channel=\"a\" start=\"20261222170000 -0400\" stop=\"20261222180000 -0400\"><title>Segundo &amp; seguinte</title></programme>"
        +"<programme channel=\"a\" start=\"20261222160000 -0400\" stop=\"20261222170000 -0400\"><title>Agora</title><desc>não guardar https://example.test/private</desc></programme>"
        +"<programme channel=\"b\" start=\"20261222200000 +0000\" stop=\"20261222210000 +0000\"><title>Outro</title></programme>"
        +"<programme channel=\"b\" start=\"20260230000000 +0000\" stop=\"20261222210000 +0000\"><title>Inválido</title></programme></tv>";
    public static void main(String[] args)throws Exception{
        long now=GuideCore.timestamp("20261222203000 +0000");
        GuideCore.Guide g=load(XML);
        Entry a=entry("Nome diferente","a","Notícias","TV ao vivo"),fallback=entry(" CANAL A ","","Notícias","TV ao vivo");
        check(g.channels()==2&&g.programmeCount==3,"XMLTV válido e horário impossível descartado");
        check("a".equals(g.match(a)),"Associação prioritária por tvg-id");
        check("a".equals(g.match(fallback)),"Associação única por nome normalizado");
        check(g.match(entry("Comum","","","TV ao vivo"))==null,"Nome ambíguo não associa canal");
        check(g.match(entry("Canal Á","id-errado","","TV ao vivo"))==null,"ID desconhecido não é trocado silenciosamente");
        check(g.now(a,now).title.equals("Agora")&&g.next(a,now).title.equals("Segundo & seguinte"),"Agora e a seguir com ordenação e entidades XML básicas");
        check(g.now(a,GuideCore.timestamp("20261222210000 +0000")).title.equals("Segundo & seguinte"),"Transição exata de programas");
        check(g.now(a,GuideCore.timestamp("20261222195900 +0000"))==null,"Sem programa antes do início");
        check(g.now(a,GuideCore.timestamp("20261222220000 +0000"))==null&&g.next(a,GuideCore.timestamp("20261222220000 +0000"))==null,"Guia vencido não inventa programação");
        check(GuideCore.timestamp("202612221630 -0400")==now&&GuideCore.timestamp("202612222030")==now,"Fuso horário e UTC padrão");
        check(GuideCore.timestamp("20260230000000 +0000")==-1&&GuideCore.timestamp("20261222203000 +1460")==-1,"Datas e offsets inválidos rejeitados");
        check(g.schedule(a,now,1).size()==1&&g.schedule(a,now,10).size()==2,"Programação futura limitada");
        ByteArrayOutputStream gz=new ByteArrayOutputStream();try(GZIPOutputStream zip=new GZIPOutputStream(gz)){zip.write(XML.getBytes(StandardCharsets.UTF_8));}
        check(GuideCore.parse(new ByteArrayInputStream(gz.toByteArray())).programmeCount==3,"XMLTV compactado GZIP");
        byte[] cache=GuideCore.encode(g);GuideCore.Guide cached=GuideCore.decode(cache);
        check(cached.now(a,now).title.equals("Agora")&&cached.importedAt==g.importedAt,"Cache sanitizado mantém programação");
        check(!new String(cache,StandardCharsets.ISO_8859_1).contains("example.test/private"),"Cache não contém URLs ou descrição original");
        rejects(()->GuideCore.decode(Arrays.copyOf(cache,cache.length-1)),"Cache truncado rejeitado");
        rejects(()->load("<!DOCTYPE tv [<!ENTITY xxe SYSTEM 'file:///etc/passwd'>]><tv>&xxe;</tv>"),"Entidades externas e DTD arbitrário rejeitados");
        rejects(()->load("<!DOCTYPE tv SYSTEM 'https://example.test/xxe'><tv/>"),"Recursos DTD remotos rejeitados");
        rejects(()->load("<html/>"),"Página HTML rejeitada");
        rejects(()->load("<tv><programme channel='a' start='20261222203000 +0000'><title>Sem fim</title></programme></tv>"),"Horário final desconhecido não é inventado");
        rejects(()->GuideCore.parse(new ByteArrayInputStream(new byte[GuideCore.MAX_BYTES+1])),"Limite de tamanho do arquivo");
        ByteArrayOutputStream bomb=new ByteArrayOutputStream();try(GZIPOutputStream zip=new GZIPOutputStream(bomb)){zip.write(new byte[GuideCore.MAX_BYTES+1]);}
        rejects(()->GuideCore.parse(new ByteArrayInputStream(bomb.toByteArray())),"Limite após descompactação");
        String overlap="<tv><programme channel='a' start='20261222200000' stop='20261222210000'><title>Um</title></programme><programme channel='a' start='20261222201500' stop='20261222213000'><title>Dois</title></programme></tv>";
        check(load(overlap).now(a,now)==null,"Sobreposição não declarada como programa atual");
        List<Entry> parsed=LibraryCore.parse("#EXTM3U\n#EXTINF:-1 tvg-id=\"a\" group-title=\"Notícias\",Canal A\nhttps://example.test/a\n#EXTINF:-1 tvg-id=\"b\" group-title=\"Esportes\",Canal B\nhttps://example.test/b\n#EXTINF:-1 group-title=\"Filmes\",Filme\nhttps://example.test/f",null);
        check(parsed.get(0).tvgId.equals("a")&&parsed.get(0).category.equals("TV ao vivo")&&parsed.get(2).tvgId.isEmpty(),"M3U preserva tvg-id sem vazar para entrada seguinte");
        check(LibraryCore.search(parsed,"TV ao vivo","").size()==2,"Canais esportivos identificados aparecem em TV ao vivo");
        parsed.get(1).favorite=true;
        check(LibraryCore.organizeChannels(parsed,null,true).get(0)==parsed.get(1),"Favoritos primeiro, sem alterar biblioteca");
        check(LibraryCore.organizeChannels(parsed,null,false).get(0)==parsed.get(0)&&parsed.size()==3,"Ordem alfabética sem excluir fontes");
        check(LibraryCore.organizeChannels(parsed,"Esportes",true).size()==1,"Filtro inteligente por grupo");
        String duplicated="<tv><programme channel='a' start='20261222200000' stop='20261222210000'><title>Um</title></programme><programme channel='a' start='20261222200000' stop='20261222210000'><title>Um</title></programme></tv>";
        GuideCore.Guide dup=load(duplicated);
        check(dup.programmeCount==1&&dup.now(a,now).title.equals("Um"),"Programas idênticos deduplicados");
        StringBuilder stress=new StringBuilder("<tv>");
        java.text.SimpleDateFormat f=new java.text.SimpleDateFormat("yyyyMMddHHmmss Z",Locale.US);f.setTimeZone(TimeZone.getTimeZone("UTC"));
        for(int j=0;j<100;j++)for(int k=0;k<100;k++){
            String from=f.format(new Date(now+k*60000L)),to=f.format(new Date(now+(k+1)*60000L));
            stress.append("<programme channel='qa").append(j).append("' start='").append(from).append("' stop='").append(to).append("'><title>Teste ").append(k).append("</title></programme>");
        }
        stress.append("</tv>");long t=System.nanoTime();GuideCore.Guide large=load(stress.toString());
        check(large.programmeCount==10000&&large.channels()==100&&large.now(entry("QA","qa99","","TV ao vivo"),now+99500).title.equals("Teste 1"),"10 mil programas indexados e consultados");
        System.out.println("Bancada 10k: "+((System.nanoTime()-t)/1000000)+" ms");
        System.out.println("TOTAL GUIDE "+checks+" testes aprovados.");
    }
}
