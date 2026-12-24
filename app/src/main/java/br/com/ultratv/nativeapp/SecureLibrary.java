package br.com.ultratv.nativeapp;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.GeneralSecurityException;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** Device-local authenticated encryption. No cloud keys or network synchronization. */
final class SecureLibrary {
    private static final String ALIAS="ultratv-library-v1";
    private final AtomicFile file,guideFile,profilesFile;
    private final File directory,artworkDirectory;private final String profileId;
    SecureLibrary(Context context){this(context,ProfileCore.OWNER);}
    SecureLibrary(Context context,String id){
        if(!ProfileCore.OWNER.equals(id)&&!id.matches("[a-f0-9]{32}"))throw new IllegalArgumentException("Perfil inválido.");
        directory=context.getFilesDir();profileId=id;String prefix=ProfileCore.OWNER.equals(id)?"":"profile-"+id+"-";
        file=new AtomicFile(new File(directory,prefix+"library.v1.enc"));guideFile=new AtomicFile(new File(directory,prefix+"guide.v1.enc"));
        profilesFile=new AtomicFile(new File(directory,"profiles.v1.enc"));artworkDirectory=new File(directory,prefix+"artwork-v1");
    }
    private void libraryAad(Cipher cipher){if(!ProfileCore.OWNER.equals(profileId))cipher.updateAAD(("ultratv-library-"+profileId).getBytes(StandardCharsets.UTF_8));}
    private byte[] guideAad(){return (ProfileCore.OWNER.equals(profileId)?"ultratv-guide-v1":"ultratv-guide-v1-"+profileId).getBytes(StandardCharsets.UTF_8);}
    private static synchronized javax.crypto.SecretKey key(boolean create) throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(ALIAS))return (javax.crypto.SecretKey)ks.getKey(ALIAS,null);
        if(!create)throw new GeneralSecurityException("Chave da biblioteca indisponível");
        KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).setKeySize(256).build());
        return gen.generateKey();
    }
    List<LibraryCore.Entry> read() throws Exception {
        byte[] raw;
        try{raw=file.readFully();}catch(FileNotFoundException ex){return new ArrayList<>();}
        if(raw.length<29||raw.length>16_000_000||raw[0]!=1)throw new IOException("Formato da biblioteca inválido");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Arrays.copyOfRange(raw,1,13)));
        libraryAad(c);JSONArray list=new JSONArray(new String(c.doFinal(raw,13,raw.length-13),StandardCharsets.UTF_8));
        if(list.length()>LibraryCore.MAX_ITEMS)throw new IOException("Biblioteca excede o limite");
        List<LibraryCore.Entry> out=new ArrayList<>();
        for(int i=0;i<list.length();i++){
            JSONObject j=list.getJSONObject(i);String url=LibraryCore.source(j.getString("url"),null);
            if(url==null)throw new IOException("Biblioteca inválida");
            LibraryCore.Entry e=new LibraryCore.Entry(j.getString("name"),url,j.optString("group"),j.optString("category","A revisar"),j.optString("format","auto"),j.optString("batch"),j.optString("tvgId"));
            e.favorite=j.optBoolean("favorite");e.position=Math.max(0,j.optLong("position"));e.lastDuration=Math.max(0,j.optLong("lastDuration"));e.lastPlayed=RecentCore.validTime(j.optLong("lastPlayed"),System.currentTimeMillis());out.add(e);
        }
        return out;
    }
    void write(List<LibraryCore.Entry> entries) throws Exception{
        JSONArray list=new JSONArray();
        for(LibraryCore.Entry e:entries)list.put(new JSONObject().put("name",e.name).put("url",e.url).put("group",e.group)
            .put("category",e.category).put("format",e.format).put("batch",e.batch).put("tvgId",e.tvgId).put("favorite",e.favorite).put("position",e.position).put("lastPlayed",e.lastPlayed).put("lastDuration",e.lastDuration));
        byte[] plain=list.toString().getBytes(StandardCharsets.UTF_8);
        if(plain.length>13_000_000||entries.size()>LibraryCore.MAX_ITEMS)throw new IOException("Limite da biblioteca atingido");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key(true));
        byte[] iv=c.getIV();if(iv.length!=12)throw new IOException("IV inválido");
        libraryAad(c);byte[] encrypted=c.doFinal(plain);FileOutputStream stream=null;
        try{stream=file.startWrite();stream.write(1);stream.write(iv);stream.write(encrypted);file.finishWrite(stream);}
        catch(Exception ex){if(stream!=null)file.failWrite(stream);throw ex;}
    }
    private AtomicFile artworkFile(String id){
        if(!ArtworkCore.validKey(id))throw new IllegalArgumentException("Identificador inválido.");
        return new AtomicFile(new File(artworkDirectory,id+".enc"));
    }
    private byte[] artworkAad(String id){return ("ultratv-artwork-v1-"+profileId+"-"+id).getBytes(StandardCharsets.UTF_8);}
    boolean hasArtwork(String id){return artworkFile(id).getBaseFile().exists();}
    synchronized ArtworkCore.Record readArtwork(String id)throws Exception{
        AtomicFile target=artworkFile(id);if(target.getBaseFile().length()>ArtworkCore.MAX_ENCODED+29)throw new IOException("Metadados acima do limite.");
        byte[] raw;try{raw=target.readFully();}catch(FileNotFoundException e){return ArtworkCore.empty();}
        if(raw.length<29||raw.length>ArtworkCore.MAX_ENCODED+29||raw[0]!=1)throw new IOException("Metadados inválidos.");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Arrays.copyOfRange(raw,1,13)));
        c.updateAAD(artworkAad(id));byte[] plain=c.doFinal(raw,13,raw.length-13);
        try{return ArtworkCore.decode(plain);}finally{Arrays.fill(plain,(byte)0);}
    }
    synchronized void writeArtwork(String id,ArtworkCore.Record value)throws Exception{
        AtomicFile target=artworkFile(id);
        if(value.empty()){target.delete();return;}
        if(!artworkDirectory.isDirectory()&&!artworkDirectory.mkdir())throw new IOException("Armazenamento indisponível.");
        String[] prior=artworkDirectory.list((dir,name)->name.matches("[a-f0-9]{64}\\.enc"));
        if(prior==null)throw new IOException("Armazenamento indisponível.");
        if(!target.getBaseFile().exists()&&prior.length>=ArtworkCore.MAX_RECORDS)throw new IOException("Limite de capas e sinopses.");
        byte[] plain=ArtworkCore.encode(value);
        try{
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key(true));byte[] iv=c.getIV();
            if(iv.length!=12)throw new IOException("IV inválido.");
            c.updateAAD(artworkAad(id));byte[] encrypted=c.doFinal(plain);FileOutputStream stream=null;
            try{stream=target.startWrite();stream.write(1);stream.write(iv);stream.write(encrypted);target.finishWrite(stream);}
            catch(Exception ex){if(stream!=null)target.failWrite(stream);throw ex;}
        }finally{Arrays.fill(plain,(byte)0);}
    }
    GuideCore.Guide readGuide() throws Exception {
        byte[] raw;try{raw=guideFile.readFully();}catch(FileNotFoundException e){return GuideCore.empty();}
        if(raw.length<29||raw.length>GuideCore.MAX_BYTES+29||raw[0]!=1)throw new IOException("Cache do guia inválido.");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Arrays.copyOfRange(raw,1,13)));
        c.updateAAD(guideAad());
        return GuideCore.decode(c.doFinal(raw,13,raw.length-13));
    }
    void writeGuide(GuideCore.Guide guide) throws Exception {
        byte[] plain=GuideCore.encode(guide);Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key(true));
        byte[] iv=c.getIV();if(iv.length!=12)throw new IOException("IV inválido.");
        c.updateAAD(guideAad());byte[] encrypted=c.doFinal(plain);FileOutputStream stream=null;
        try{stream=guideFile.startWrite();stream.write(1);stream.write(iv);stream.write(encrypted);guideFile.finishWrite(stream);}
        catch(Exception ex){if(stream!=null)guideFile.failWrite(stream);throw ex;}
    }
    ProfileCore.State readProfiles() throws Exception {
        byte[] raw;try{raw=profilesFile.readFully();}catch(FileNotFoundException ex){
            String[] names=directory.list();if(names==null)throw new IOException("Diretório indisponível.");
            for(String name:names)if(name.startsWith("profile-")&&name.endsWith(".enc"))throw new IOException("Metadados de perfis ausentes.");
            return ProfileCore.initial();
        }
        if(raw.length<29||raw.length>16029||raw[0]!=1)throw new IOException("Metadados de perfis inválidos.");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Arrays.copyOfRange(raw,1,13)));
        c.updateAAD("ultratv-profiles-v1".getBytes(StandardCharsets.UTF_8));return ProfileCore.decode(c.doFinal(raw,13,raw.length-13));
    }
    void writeProfiles(ProfileCore.State state) throws Exception{
        byte[] plain=ProfileCore.encode(state);if(plain.length>16000)throw new IOException("Metadados de perfis acima do limite.");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key(true));byte[] iv=c.getIV();
        if(iv.length!=12)throw new IOException("IV inválido.");c.updateAAD("ultratv-profiles-v1".getBytes(StandardCharsets.UTF_8));
        byte[] encrypted=c.doFinal(plain);FileOutputStream stream=null;
        try{stream=profilesFile.startWrite();stream.write(1);stream.write(iv);stream.write(encrypted);profilesFile.finishWrite(stream);}
        catch(Exception ex){if(stream!=null)profilesFile.failWrite(stream);throw ex;}
    }
}
