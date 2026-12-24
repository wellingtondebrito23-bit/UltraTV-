package br.com.ultratv.nativeapp;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;

/** Local presentation metadata, independent from the playback source. */
public final class ArtworkCore {
    private ArtworkCore(){}
    public static final int MAX_SYNOPSIS=1500,MAX_POSTER=240_000,MAX_ENCODED=MAX_POSTER+8000,MAX_RECORDS=256;
    public static final class Record {
        public final String synopsis;private final byte[] poster;
        public Record(String synopsis,byte[] poster)throws IOException{
            this.synopsis=clean(synopsis);
            if(poster==null)poster=new byte[0];
            if(poster.length>MAX_POSTER||poster.length>0&&!jpeg(poster))throw new IOException("Capa inválida.");
            this.poster=poster.clone();
        }
        public byte[] poster(){return poster.clone();}
        public boolean hasPoster(){return poster.length>0;}
        public boolean empty(){return synopsis.isEmpty()&&!hasPoster();}
    }
    public static String clean(String s)throws IOException{
        if(s==null)return "";if(s.length()>MAX_SYNOPSIS)throw new IOException("Sinopse acima de 1.500 caracteres.");
        StringBuilder out=new StringBuilder(s.length());for(int i=0;i<s.length();i++){char c=s.charAt(i);if(c=='\n'||c=='\t'||!Character.isISOControl(c))out.append(c);}
        return out.toString().trim();
    }
    private static boolean jpeg(byte[] b){return b.length>=8&&(b[0]&255)==255&&(b[1]&255)==216&&(b[b.length-2]&255)==255&&(b[b.length-1]&255)==217;}
    private static String key(String... fields){
        try{
            ByteArrayOutputStream raw=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(raw);
            for(String f:fields){byte[] b=f.getBytes(StandardCharsets.UTF_8);out.writeInt(b.length);out.write(b);}out.close();
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(raw.toByteArray());StringBuilder h=new StringBuilder(64);
            for(byte x:digest){h.append(Character.forDigit((x>>>4)&15,16));h.append(Character.forDigit(x&15,16));}return h.toString();
        }catch(Exception e){throw new IllegalStateException("Identificador indisponível",e);}
    }
    public static boolean validKey(String key){return key!=null&&key.matches("[a-f0-9]{64}");}
    public static String series(SeriesCore.Key k){return "Séries".equals(k.category)?key("series-v1",k.batch,k.group,k.title):key("series-v2",k.category,k.batch,k.group,k.title);}
    public static String entry(LibraryCore.Entry e){
        SeriesCore.Episode ep=SeriesCore.parse(e);if(ep!=null&&("Séries".equals(e.category)||"Doramas".equals(e.category)||e.batch.startsWith("ucatalog-v1:")))return series(ep.key);
        String source=LibraryCore.source(e.url,null);if(source==null)throw new IllegalArgumentException("Fonte inválida.");
        return key("source-v1",source);
    }
    public static Record empty(){try{return new Record("",null);}catch(IOException impossible){throw new AssertionError(impossible);}}
    public static byte[] encode(Record r)throws IOException{
        if(r==null)throw new IOException("Registro inválido.");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();try(DataOutputStream out=new DataOutputStream(bytes)){
            out.writeInt(1);out.writeUTF(r.synopsis);out.writeInt(r.poster.length);out.write(r.poster);
        }
        if(bytes.size()>MAX_ENCODED)throw new IOException("Registro acima do limite.");return bytes.toByteArray();
    }
    public static Record decode(byte[] raw)throws IOException{
        if(raw==null||raw.length>MAX_ENCODED)throw new IOException("Registro acima do limite.");
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(raw))){
            if(in.readInt()!=1)throw new IOException("Versão desconhecida.");
            String synopsis=in.readUTF();int n=in.readInt();if(n<0||n>MAX_POSTER||n>in.available())throw new IOException("Capa inválida.");
            byte[] b=new byte[n];in.readFully(b);if(in.read()!=-1)throw new IOException("Dados excedentes.");
            return new Record(synopsis,b);
        }
    }
}
