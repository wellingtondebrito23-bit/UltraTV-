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
    private final AtomicFile file,guideFile;
    SecureLibrary(Context context){file=new AtomicFile(new File(context.getFilesDir(),"library.v1.enc"));guideFile=new AtomicFile(new File(context.getFilesDir(),"guide.v1.enc"));}
    private synchronized javax.crypto.SecretKey key(boolean create) throws Exception {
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
        JSONArray list=new JSONArray(new String(c.doFinal(raw,13,raw.length-13),StandardCharsets.UTF_8));
        if(list.length()>LibraryCore.MAX_ITEMS)throw new IOException("Biblioteca excede o limite");
        List<LibraryCore.Entry> out=new ArrayList<>();
        for(int i=0;i<list.length();i++){
            JSONObject j=list.getJSONObject(i);String url=LibraryCore.source(j.getString("url"),null);
            if(url==null)throw new IOException("Biblioteca inválida");
            LibraryCore.Entry e=new LibraryCore.Entry(j.getString("name"),url,j.optString("group"),j.optString("category","A revisar"),j.optString("format","auto"),j.optString("batch"),j.optString("tvgId"));
            e.favorite=j.optBoolean("favorite");e.position=Math.max(0,j.optLong("position"));out.add(e);
        }
        return out;
    }
    void write(List<LibraryCore.Entry> entries) throws Exception{
        JSONArray list=new JSONArray();
        for(LibraryCore.Entry e:entries)list.put(new JSONObject().put("name",e.name).put("url",e.url).put("group",e.group)
            .put("category",e.category).put("format",e.format).put("batch",e.batch).put("tvgId",e.tvgId).put("favorite",e.favorite).put("position",e.position));
        byte[] plain=list.toString().getBytes(StandardCharsets.UTF_8);
        if(plain.length>13_000_000||entries.size()>LibraryCore.MAX_ITEMS)throw new IOException("Limite da biblioteca atingido");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key(true));
        byte[] iv=c.getIV();if(iv.length!=12)throw new IOException("IV inválido");
        byte[] encrypted=c.doFinal(plain);FileOutputStream stream=null;
        try{stream=file.startWrite();stream.write(1);stream.write(iv);stream.write(encrypted);file.finishWrite(stream);}
        catch(Exception ex){if(stream!=null)file.failWrite(stream);throw ex;}
    }
    GuideCore.Guide readGuide() throws Exception {
        byte[] raw;try{raw=guideFile.readFully();}catch(FileNotFoundException e){return GuideCore.empty();}
        if(raw.length<29||raw.length>GuideCore.MAX_BYTES+29||raw[0]!=1)throw new IOException("Cache do guia inválido.");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Arrays.copyOfRange(raw,1,13)));
        c.updateAAD("ultratv-guide-v1".getBytes(StandardCharsets.UTF_8));
        return GuideCore.decode(c.doFinal(raw,13,raw.length-13));
    }
    void writeGuide(GuideCore.Guide guide) throws Exception {
        byte[] plain=GuideCore.encode(guide);Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key(true));
        byte[] iv=c.getIV();if(iv.length!=12)throw new IOException("IV inválido.");
        c.updateAAD("ultratv-guide-v1".getBytes(StandardCharsets.UTF_8));byte[] encrypted=c.doFinal(plain);FileOutputStream stream=null;
        try{stream=guideFile.startWrite();stream.write(1);stream.write(iv);stream.write(encrypted);guideFile.finishWrite(stream);}
        catch(Exception ex){if(stream!=null)guideFile.failWrite(stream);throw ex;}
    }
}
