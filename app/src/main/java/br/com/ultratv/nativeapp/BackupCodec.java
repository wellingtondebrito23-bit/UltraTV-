package br.com.ultratv.nativeapp;

import java.io.*;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Portable encrypted backup, independent of device-local Android Keystore. */
public final class BackupCodec {
    private BackupCodec(){}
    private static final byte[] MAGIC={'U','T','V','B',2};
    private static final int SALT=16, IV=12, TAG=16, HEADER=MAGIC.length+SALT+IV, ITERATIONS=600_000;
    public static final int MAX_PLAIN=13_000_000, MAX_FILE=MAX_PLAIN+HEADER+TAG;
    private static final Set<String> CATEGORIES=new HashSet<>(Arrays.asList("TV ao vivo","Filmes","Séries","Esportes","Infantil","Animes","Doramas","Rádios","A revisar"));
    private static final Set<String> FORMATS=new HashSet<>(Arrays.asList("auto","hls","dash","file"));
    private static void password(char[] pass){
        if(pass==null||pass.length<12||pass.length>128)throw new IllegalArgumentException("Frase de recuperação: entre 12 e 128 caracteres.");
        boolean nonblank=false;for(char c:pass)if(!Character.isWhitespace(c)){nonblank=true;break;}
        if(!nonblank)throw new IllegalArgumentException("Frase de recuperação inválida.");
    }
    private static byte[] key(char[] pass,byte[] salt) throws GeneralSecurityException{
        PBEKeySpec spec=new PBEKeySpec(pass,salt,ITERATIONS,256);
        try{return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();}
        finally{spec.clearPassword();}
    }
    private static String checked(String value,int max) throws IOException{
        if(value==null||value.length()>max)throw new IOException("Campo inválido no backup.");
        return value;
    }
    private static void validate(LibraryCore.Entry e) throws IOException{
        if(e==null)throw new IOException("Registro inválido.");
        checked(e.name,1000);checked(e.group,1000);checked(e.batch,256);checked(e.tvgId,200);
        if(LibraryCore.source(e.url,null)==null||!CATEGORIES.contains(e.category)||!FORMATS.contains(e.format)||e.position<0)
            throw new IOException("Registro inválido.");
    }
    private static byte[] serialize(List<LibraryCore.Entry> entries) throws IOException{
        if(entries.size()>LibraryCore.MAX_ITEMS)throw new IOException("Limite de fontes.");
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(buffer)){
            out.writeInt(entries.size());
            for(LibraryCore.Entry e:entries){
                validate(e);out.writeUTF(e.name);out.writeUTF(e.url);out.writeUTF(e.group);out.writeUTF(e.category);out.writeUTF(e.format);out.writeUTF(e.batch);out.writeUTF(e.tvgId);out.writeBoolean(e.favorite);out.writeLong(e.position);
                if(buffer.size()>MAX_PLAIN)throw new IOException("Backup acima do limite.");
            }
        }return buffer.toByteArray();
    }
    private static List<LibraryCore.Entry> deserialize(byte[] data,int version) throws IOException{
        if(data.length>MAX_PLAIN)throw new IOException("Backup acima do limite.");
        ArrayList<LibraryCore.Entry> rows=new ArrayList<>();HashSet<String> seen=new HashSet<>();
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(data))){
            int count=in.readInt();if(count<0||count>LibraryCore.MAX_ITEMS)throw new IOException("Quantidade inválida.");
            for(int i=0;i<count;i++){
                LibraryCore.Entry e=new LibraryCore.Entry(in.readUTF(),in.readUTF(),in.readUTF(),in.readUTF(),in.readUTF(),in.readUTF(),version>=2?in.readUTF():"");
                e.favorite=in.readBoolean();e.position=in.readLong();validate(e);
                if(!seen.add(LibraryCore.source(e.url,null)))throw new IOException("Fonte duplicada no backup.");
                rows.add(e);
            }
            if(in.read()!=-1)throw new IOException("Dados excedentes no backup.");
        }
        return rows;
    }
    public static byte[] seal(List<LibraryCore.Entry> entries,char[] pass) throws IOException,GeneralSecurityException{
        password(pass);byte[] plain=serialize(entries),derived=null;
        try{
            byte[] salt=new byte[SALT],iv=new byte[IV],header=new byte[HEADER];
            SecureRandom rng=new SecureRandom();rng.nextBytes(salt);rng.nextBytes(iv);
            System.arraycopy(MAGIC,0,header,0,MAGIC.length);
            System.arraycopy(salt,0,header,MAGIC.length,SALT);System.arraycopy(iv,0,header,MAGIC.length+SALT,IV);
            derived=key(pass,salt);
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(derived,"AES"),new GCMParameterSpec(128,iv));cipher.updateAAD(header);
            byte[] encrypted=cipher.doFinal(plain);
            byte[] output=Arrays.copyOf(header,header.length+encrypted.length);
            System.arraycopy(encrypted,0,output,header.length,encrypted.length);return output;
        }finally{Arrays.fill(plain,(byte)0);if(derived!=null)Arrays.fill(derived,(byte)0);}
    }
    public static List<LibraryCore.Entry> open(byte[] encrypted,char[] pass) throws IOException,GeneralSecurityException{
        password(pass);
        if(encrypted==null||encrypted.length<HEADER+TAG+4||encrypted.length>MAX_FILE)throw new IOException("Tamanho inválido.");
        for(int i=0;i<MAGIC.length-1;i++)if(encrypted[i]!=MAGIC[i])throw new IOException("Formato de backup desconhecido.");
        int version=encrypted[MAGIC.length-1];if(version!=1&&version!=2)throw new IOException("Versão desconhecida.");
        byte[] header=Arrays.copyOf(encrypted,HEADER),salt=Arrays.copyOfRange(header,MAGIC.length,MAGIC.length+SALT);
        byte[] iv=Arrays.copyOfRange(header,MAGIC.length+SALT,HEADER),derived=null,plain=null;
        try{
            derived=key(pass,salt);
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,new SecretKeySpec(derived,"AES"),new GCMParameterSpec(128,iv));cipher.updateAAD(header);
            plain=cipher.doFinal(encrypted,HEADER,encrypted.length-HEADER);
            return deserialize(plain,version);
        }finally{if(derived!=null)Arrays.fill(derived,(byte)0);if(plain!=null)Arrays.fill(plain,(byte)0);}
    }
    public static byte[] read(InputStream input) throws IOException{
        if(input==null)throw new IOException("Arquivo indisponível.");
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();byte[] chunk=new byte[8192];int n,total=0;
        while((n=input.read(chunk))!=-1){if(n==0)throw new IOException("Leitura do backup interrompida.");total+=n;if(total>MAX_FILE)throw new IOException("Backup acima do limite.");buffer.write(chunk,0,n);}
        return buffer.toByteArray();
    }
}
