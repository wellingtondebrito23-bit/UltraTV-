package br.com.ultratv.nativeapp;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Native-only portable encrypted vault protocol. Transport, authentication and UI are separate. */
public final class NativeSyncCodec {
    private NativeSyncCodec(){}
    public static final int MAX_PLAIN=1024*1024;
    private static final byte[] MAGIC={'U','T','V','N',1};
    private static final Set<String> CATS=new HashSet<>(Arrays.asList("TV ao vivo","Filmes","Séries","Esportes","Infantil","Animes","Doramas","Rádios","A revisar"));
    private static final Set<String> FORMATS=new HashSet<>(Arrays.asList("auto","hls","dash","file"));
    public static String newCode(){
        byte[] raw=new byte[32];new SecureRandom().nextBytes(raw);
        try{return b64(raw);}finally{Arrays.fill(raw,(byte)0);}
    }
    private static String b64(byte[] b){return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
    private static byte[] from64(String s,int max){
        if(s==null||s.isEmpty()||s.length()>max)throw new IllegalArgumentException("Pacote ou código inválido.");
        for(int k=0;k<s.length();k++){char c=s.charAt(k);if(!(c>='A'&&c<='Z'||c>='a'&&c<='z'||c>='0'&&c<='9'||c=='-'||c=='_'))throw new IllegalArgumentException("Base64 inválido.");}
        byte[] b=Base64.getUrlDecoder().decode(s);if(!b64(b).equals(s))throw new IllegalArgumentException("Base64 não canônico.");return b;
    }
    private static String digest(String kind,byte[] raw)throws GeneralSecurityException{
        MessageDigest md=MessageDigest.getInstance("SHA-256");md.update(("UltraTV native vault 1:"+kind+":").getBytes(StandardCharsets.UTF_8));byte[] d=md.digest(raw);
        StringBuilder hex=new StringBuilder(64);char[] alphabet="0123456789abcdef".toCharArray();for(byte b:d){hex.append(alphabet[(b&255)>>>4]).append(alphabet[b&15]);}return hex.toString();
    }
    public static final class Material implements AutoCloseable{
        public final String id,token;private final byte[] raw;
        private boolean closed;
        Material(byte[] key)throws GeneralSecurityException{raw=key.clone();id=digest("id",raw);token=digest("auth",raw);}
        void ready(){if(closed)throw new IllegalStateException("Chave encerrada.");}
        @Override public void close(){Arrays.fill(raw,(byte)0);closed=true;}
    }
    public static Material material(String code)throws GeneralSecurityException{
        byte[] raw=from64(code==null?null:code.trim(),43);
        try{if(raw.length!=32)throw new IllegalArgumentException("Código inválido.");return new Material(raw);}
        finally{Arrays.fill(raw,(byte)0);}
    }
    public static final class Envelope{
        public final int version;public final String iv,data;
        public Envelope(int version,String iv,String data){this.version=version;this.iv=iv;this.data=data;}
    }
    public static Envelope seal(Material m,byte[] payload)throws GeneralSecurityException{
        m.ready();if(payload==null||payload.length>MAX_PLAIN)throw new IllegalArgumentException("Biblioteca excede 1 MB.");
        byte[] iv=new byte[12];new SecureRandom().nextBytes(iv);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(m.raw,"AES"),new GCMParameterSpec(128,iv));
        cipher.updateAAD(m.id.getBytes(StandardCharsets.UTF_8));return new Envelope(1,b64(iv),b64(cipher.doFinal(payload)));
    }
    public static byte[] open(Material m,Envelope e)throws GeneralSecurityException{
        m.ready();if(e==null||e.version!=1)throw new IllegalArgumentException("Envelope inválido.");
        byte[] iv=from64(e.iv,16),data=from64(e.data,((MAX_PLAIN+16)*4+2)/3);
        if(iv.length!=12||data.length<16||data.length>MAX_PLAIN+16)throw new IllegalArgumentException("Envelope inválido.");
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,new SecretKeySpec(m.raw,"AES"),new GCMParameterSpec(128,iv));
        cipher.updateAAD(m.id.getBytes(StandardCharsets.UTF_8));return cipher.doFinal(data);
    }
    private static void validate(LibraryCore.Entry e)throws IOException{
        if(e==null||e.name==null||e.name.length()>200||e.group==null||e.group.length()>120||e.batch==null||e.batch.length()>256||
            e.tvgId==null||e.tvgId.length()>200||!CATS.contains(e.category)||!FORMATS.contains(e.format)||LibraryCore.source(e.url,null)==null||e.position<0)
            throw new IOException("Registro de sincronização inválido.");
    }
    public static byte[] pack(List<LibraryCore.Entry> entries)throws IOException{
        if(entries.size()>LibraryCore.MAX_ITEMS)throw new IOException("Muitas fontes.");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();Set<String> seen=new HashSet<>();
        try(DataOutputStream out=new DataOutputStream(bytes)){
            out.write(MAGIC);out.writeInt(entries.size());
            for(LibraryCore.Entry e:entries){
                validate(e);if(!seen.add(LibraryCore.source(e.url,null)))throw new IOException("Fonte duplicada.");
                out.writeUTF(e.name);out.writeUTF(e.url);out.writeUTF(e.group);out.writeUTF(e.category);out.writeUTF(e.format);out.writeUTF(e.batch);out.writeUTF(e.tvgId);out.writeBoolean(e.favorite);out.writeLong(e.position);
                if(bytes.size()>MAX_PLAIN)throw new IOException("Biblioteca excede 1 MB.");
            }
        }return bytes.toByteArray();
    }
    public static List<LibraryCore.Entry> unpack(byte[] payload)throws IOException{
        if(payload==null||payload.length>MAX_PLAIN)throw new IOException("Pacote inválido.");
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(payload))){
            for(byte b:MAGIC)if(in.readByte()!=b)throw new IOException("Formato de sincronização nativo desconhecido.");
            int n=in.readInt();if(n<0||n>LibraryCore.MAX_ITEMS)throw new IOException("Limite de fontes.");
            ArrayList<LibraryCore.Entry> entries=new ArrayList<>();Set<String> seen=new HashSet<>();
            for(int i=0;i<n;i++){
                LibraryCore.Entry e=new LibraryCore.Entry(in.readUTF(),in.readUTF(),in.readUTF(),in.readUTF(),in.readUTF(),in.readUTF(),in.readUTF());e.favorite=in.readBoolean();e.position=in.readLong();validate(e);
                if(!seen.add(LibraryCore.source(e.url,null)))throw new IOException("Fonte duplicada.");entries.add(e);
            }
            if(in.read()!=-1)throw new IOException("Dados excedentes.");return entries;
        }
    }
    // Revision 0 means remote absent. Existing, unseen versions require explicit receipt/review.
    public static long expectedRevision(long remote,Long known){
        if(remote<0)throw new IllegalArgumentException("Revisão remota inválida.");
        if(remote==0)return 0;
        if(known==null||known.longValue()!=remote)throw new IllegalStateException("Receba a revisão remota antes de enviar.");
        return remote;
    }
}
