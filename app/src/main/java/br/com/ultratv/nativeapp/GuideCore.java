package br.com.ultratv.nativeapp;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.text.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.regex.*;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;

/** Bounded XMLTV reader: no external resources, no embedded entities, no stream URLs. */
public final class GuideCore {
    private GuideCore(){}
    public static final int MAX_BYTES=8_000_000, MAX_CHANNELS=5000, MAX_PROGRAMMES=50000;
    public static final class Programme {
        public final String title; public final long start,end;
        Programme(String title,long start,long end){this.title=title;this.start=start;this.end=end;}
    }
    private static final Pattern TIME=Pattern.compile("(\\d{12}(?:\\d{2})?)(?:\\s+([+-]\\d{4}))?");
    private static final ThreadLocal<SimpleDateFormat> CLOCK=new ThreadLocal<SimpleDateFormat>(){
        @Override protected SimpleDateFormat initialValue(){SimpleDateFormat f=new SimpleDateFormat("yyyyMMddHHmmss Z",Locale.US);f.setLenient(false);return f;}
    };
    private static final class Channel {
        final String id;
        final Set<String> names=new LinkedHashSet<>();
        final ArrayList<Programme> programmes=new ArrayList<>();
        long[] maxEnd;
        Channel(String id){this.id=id;}
    }
    public static final class Guide {
        private final Map<String,Channel> channels;
        private final Map<String,String> aliases=new HashMap<>();
        public final int programmeCount;
        public final long importedAt;
        Guide(Map<String,Channel> c,long importedAt){
            channels=c;this.importedAt=importedAt;int count=0;
            for(Channel ch:c.values()){
                Collections.sort(ch.programmes,(a,b)->{int c1=Long.compare(a.start,b.start);if(c1!=0)return c1;int c2=Long.compare(a.end,b.end);return c2!=0?c2:a.title.compareTo(b.title);});
                int kept=0;Programme previous=null;
                for(Programme p:ch.programmes){
                    if(previous!=null&&previous.start==p.start&&previous.end==p.end&&previous.title.equals(p.title))continue;
                    ch.programmes.set(kept++,p);previous=p;
                }
                if(kept<ch.programmes.size())ch.programmes.subList(kept,ch.programmes.size()).clear();
                ch.maxEnd=new long[kept];long maximum=0;
                for(int k=0;k<kept;k++){maximum=Math.max(maximum,ch.programmes.get(k).end);ch.maxEnd[k]=maximum;}
                count+=ch.programmes.size();
                for(String name:ch.names){
                    String n=LibraryCore.normalize(name);if(n.isEmpty())continue;
                    if(!aliases.containsKey(n))aliases.put(n,ch.id);
                    else if(!ch.id.equals(aliases.get(n)))aliases.put(n,"");
                }
            }
            programmeCount=count;
        }
        public int channels(){return channels.size();}
        public String match(LibraryCore.Entry e){
            if(!e.tvgId.isEmpty())return channels.containsKey(e.tvgId)?e.tvgId:null;
            String id=aliases.get(LibraryCore.normalize(e.name));return id==null||id.isEmpty()?null:id;
        }
        private static int after(Channel c,long time){
            int lo=0,hi=c.programmes.size();while(lo<hi){int mid=(lo+hi)>>>1;if(c.programmes.get(mid).start<=time)lo=mid+1;else hi=mid;}return lo;
        }
        private static int firstNotEnded(Channel c,long time){
            int lo=0,hi=c.maxEnd.length;while(lo<hi){int mid=(lo+hi)>>>1;if(c.maxEnd[mid]<=time)lo=mid+1;else hi=mid;}return lo;
        }
        public List<Programme> schedule(LibraryCore.Entry e,long now,int limit){
            String id=match(e);if(id==null||limit<1)return Collections.emptyList();
            ArrayList<Programme> result=new ArrayList<>();Channel c=channels.get(id);
            for(int k=firstNotEnded(c,now);k<c.programmes.size();k++){Programme p=c.programmes.get(k);if(p.end>now){result.add(p);if(result.size()>=Math.min(limit,100))break;}}
            return result;
        }
        // Ambiguous overlapping schedules do not claim one programme is currently live.
        public Programme now(LibraryCore.Entry e,long time){
            String id=match(e);if(id==null)return null;Programme active=null;Channel c=channels.get(id);
            for(int k=after(c,time)-1;k>=0&&c.maxEnd[k]>time;k--){
                Programme p=c.programmes.get(k);if(p.end>time){if(active!=null)return null;active=p;}
            }
            return active;
        }
        public Programme next(LibraryCore.Entry e,long time){
            String id=match(e);if(id==null)return null;Channel c=channels.get(id);int k=after(c,time);
            return k<c.programmes.size()?c.programmes.get(k):null;
        }
    }
    public static Guide empty(){return new Guide(new LinkedHashMap<>(),0);}
    private static byte[] bounded(InputStream input,int max) throws IOException{
        if(input==null)throw new IOException("Arquivo indisponível.");
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;long started=System.nanoTime();
        while((n=input.read(buf))!=-1){if(n==0||out.size()+n>max||System.nanoTime()-started>45_000_000_000L)throw new IOException("Guia excede o limite ou leitura interrompida.");out.write(buf,0,n);}
        return out.toByteArray();
    }
    // Full second/minute precision with explicit numerical offset, UTC when no offset is supplied.
    public static long timestamp(String value){
        if(value==null)return -1;
        Matcher match=TIME.matcher(value.trim());if(!match.matches())return -1;
        String digits=match.group(1);if(digits.length()==12)digits+="00";
        String offset=match.group(2)==null?"+0000":match.group(2);
        int hh=Integer.parseInt(offset.substring(1,3)),mm=Integer.parseInt(offset.substring(3,5));
        if(hh>14||mm>59||hh==14&&mm!=0)return -1;
        try{return CLOCK.get().parse(digits+" "+offset).getTime();}catch(ParseException e){return -1;}
    }
    private static String id(String raw){return raw==null||raw.trim().isEmpty()||raw.length()>200?"":raw.trim();}
    private static String clean(String s,int max){return LibraryCore.truncate(s==null?"":s.replaceAll("\\s+"," ").trim(),max);}
    public static Guide parse(InputStream input) throws Exception{
        byte[] data=bounded(input,MAX_BYTES);
        if(data.length>=2&&(data[0]&255)==31&&(data[1]&255)==139)
            try(GZIPInputStream zip=new GZIPInputStream(new ByteArrayInputStream(data))){data=bounded(zip,MAX_BYTES);}
        String xml=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString();
        if(xml.startsWith("\uFEFF"))xml=xml.substring(1);
        // Canonical XMLTV DTD declaration is inert; never access the external file.
        xml=xml.replaceFirst("(?s)<!DOCTYPE\\s+tv\\s+SYSTEM\\s+(?:\"xmltv\\.dtd\"|'xmltv\\.dtd')\\s*>","");
        if(xml.contains("<!DOCTYPE")||xml.contains("<!ENTITY"))throw new IOException("DTD ou entidade não permitida.");
        SAXParserFactory factory=SAXParserFactory.newInstance();factory.setNamespaceAware(false);
        XMLReader reader=factory.newSAXParser().getXMLReader();
        for(String feature:new String[]{"http://xml.org/sax/features/external-general-entities","http://xml.org/sax/features/external-parameter-entities","http://apache.org/xml/features/nonvalidating/load-external-dtd"}){
            try{reader.setFeature(feature,false);}catch(SAXNotRecognizedException|SAXNotSupportedException ignored){}
        }
        reader.setEntityResolver((publicId,systemId)->{throw new SAXException("Entidade externa bloqueada.");});
        Handler h=new Handler();reader.setContentHandler(h);reader.setErrorHandler(h);
        reader.parse(new InputSource(new StringReader(xml)));
        if(!h.root||h.count==0)throw new IOException("Nenhum programa com horário válido.");
        return new Guide(h.channels,System.currentTimeMillis());
    }
    private static final class Handler extends DefaultHandler {
        final Map<String,Channel> channels=new LinkedHashMap<>();
        int depth,count,elements;boolean root;
        Channel channel;String programmeId,title;long start,end;
        String capture="";StringBuilder value=new StringBuilder();
        Channel channel(String id)throws SAXException{
            Channel existing=channels.get(id);if(existing!=null)return existing;
            if(channels.size()>=MAX_CHANNELS)throw new SAXException("Limite de canais.");
            Channel c=new Channel(id);channels.put(id,c);return c;
        }
        @Override public void startElement(String uri,String local,String q,Attributes a)throws SAXException{
            if(++depth>32||++elements>700000)throw new SAXException("Guia muito complexo.");
            if(depth==1){if(!q.equals("tv"))throw new SAXException("Raiz XMLTV inválida.");root=true;}
            else if(depth==2){
                channel=null;programmeId=null;title="";
                if(q.equals("channel")){String key=id(a.getValue("id"));if(!key.isEmpty())channel=channel(key);}
                else if(q.equals("programme")){programmeId=id(a.getValue("channel"));start=timestamp(a.getValue("start"));end=timestamp(a.getValue("stop"));}
            }else if(depth==3&&((channel!=null&&q.equals("display-name"))||(programmeId!=null&&q.equals("title")&&title.isEmpty()))){
                capture=q;value.setLength(0);
            }
        }
        @Override public void characters(char[] c,int s,int n){
            if(!capture.isEmpty()&&value.length()<1000)value.append(c,s,Math.min(n,1000-value.length()));
        }
        @Override public void endElement(String uri,String local,String q)throws SAXException{
            if(depth==3&&q.equals(capture)){
                String text=clean(value.toString(),300);
                if(!text.isEmpty()){
                    if(q.equals("display-name")&&channel!=null&&channel.names.size()<12)channel.names.add(text);
                    if(q.equals("title"))title=text;
                }
                capture="";
            }
            if(depth==2&&q.equals("programme")&&programmeId!=null&&!programmeId.isEmpty()&&start>=0&&end>start&&end-start<=14L*86400000&&!title.isEmpty()){
                if(++count>MAX_PROGRAMMES)throw new SAXException("Limite de programas.");
                channel(programmeId).programmes.add(new Programme(title,start,end));
            }
            depth--;
        }
        @Override public void error(SAXParseException e)throws SAXException{throw e;}
        @Override public void fatalError(SAXParseException e)throws SAXException{throw e;}
    }
    // Sanitized cache (no raw feeds, links, icons or descriptions). Stored encrypted by Android.
    public static byte[] encode(Guide guide)throws IOException{
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        try(DataOutputStream o=new DataOutputStream(buf)){
            o.writeInt(1);o.writeLong(guide.importedAt);o.writeInt(guide.channels.size());
            for(Channel c:guide.channels.values()){
                o.writeUTF(c.id);o.writeInt(c.names.size());for(String n:c.names)o.writeUTF(n);
                o.writeInt(c.programmes.size());for(Programme p:c.programmes){o.writeUTF(p.title);o.writeLong(p.start);o.writeLong(p.end);}
                if(buf.size()>MAX_BYTES)throw new IOException("Cache do guia acima do limite.");
            }
        }
        return buf.toByteArray();
    }
    public static Guide decode(byte[] bytes)throws IOException{
        if(bytes==null||bytes.length>MAX_BYTES)throw new IOException("Cache inválido.");
        Map<String,Channel> channels=new LinkedHashMap<>();int total=0;
        try(DataInputStream i=new DataInputStream(new ByteArrayInputStream(bytes))){
            if(i.readInt()!=1)throw new IOException("Cache desconhecido.");long date=i.readLong();int n=i.readInt();
            if(n<0||n>MAX_CHANNELS)throw new IOException("Limite de canais.");
            for(int k=0;k<n;k++){
                String key=id(i.readUTF());if(key.isEmpty()||channels.containsKey(key))throw new IOException("Canal inválido.");
                Channel c=new Channel(key);int names=i.readInt();if(names<0||names>12)throw new IOException("Nomes inválidos.");
                for(int a=0;a<names;a++){String s=i.readUTF();if(s.isEmpty()||s.length()>300)throw new IOException("Nome inválido.");c.names.add(s);}
                int count=i.readInt();if(count<0||count>MAX_PROGRAMMES-total)throw new IOException("Limite de programas.");total+=count;
                for(int a=0;a<count;a++){
                    String title=i.readUTF();long start=i.readLong(),end=i.readLong();
                    if(title.isEmpty()||title.length()>300||start<0||end<=start||end-start>14L*86400000)throw new IOException("Programa inválido.");
                    c.programmes.add(new Programme(title,start,end));
                }
                channels.put(key,c);
            }
            if(i.read()!=-1)throw new IOException("Dados excedentes.");
            return new Guide(channels,date);
        }
    }
}
