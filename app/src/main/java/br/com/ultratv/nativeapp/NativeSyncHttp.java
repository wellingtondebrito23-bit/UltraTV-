package br.com.ultratv.nativeapp;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;
import javax.net.ssl.HttpsURLConnection;

/** The native vault uses platform HTTPS validation; rejects redirects, credentials in URLs and unbounded responses. */
public final class NativeSyncHttp {
    private NativeSyncHttp(){}
    public static final String DEFAULT_ORIGIN="https://ultratv-sync-homologacao.workspace-de-8016.chatgpt.site";
    private static final int MAX_WIRE=1_400_000+2048;
    private static final long MAX_REVISION=9007199254740991L;
    private static final Pattern RECEIVED=Pattern.compile("\\A\\s*\\{\\s*\"revision\"\\s*:\\s*(\\d{1,16})\\s*,\\s*\"envelope\"\\s*:\\s*\\{\\s*\"version\"\\s*:\\s*1\\s*,\\s*\"iv\"\\s*:\\s*\"([A-Za-z0-9_-]{16})\"\\s*,\\s*\"data\"\\s*:\\s*\"([A-Za-z0-9_-]+)\"\\s*\\}\\s*\\}\\s*\\z");
    private static final Pattern WRITTEN=Pattern.compile("\\A\\s*\\{\\s*\"revision\"\\s*:\\s*(\\d{1,16})\\s*\\}\\s*\\z");
    public static String origin(String text){
        try{
            if(text==null||text.length()>512)return null;URI u=new URI(text.trim());
            if(!"https".equalsIgnoreCase(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getRawQuery()!=null||u.getRawFragment()!=null||u.getPort()==0||u.getPort()>65535)return null;
            if(u.getRawPath()!=null&&!u.getRawPath().isEmpty()&&!u.getRawPath().equals("/"))return null;
            return new URI("https",null,u.getHost().toLowerCase(Locale.ROOT),u.getPort()==443?-1:u.getPort(),null,null,null).toASCIIString();
        }catch(Exception e){return null;}
    }
    public static final class Remote {
        public final long revision;public final List<LibraryCore.Entry> rows;
        Remote(long revision,List<LibraryCore.Entry> rows){this.revision=revision;this.rows=Collections.unmodifiableList(rows);}
    }
    public static final class Failure extends IOException{
        public final int status;
        Failure(int status,String message){super(message);this.status=status;}
    }
    private static HttpsURLConnection connection(String url,NativeSyncCodec.Material key,String method,long revision)throws IOException{
        String base=origin(url);if(base==null)throw new IOException("Endereço HTTPS inválido.");
        HttpsURLConnection c=(HttpsURLConnection)new URL(base+"/api/v1/vault/"+key.id).openConnection();
        c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setConnectTimeout(12000);c.setReadTimeout(20000);c.setRequestMethod(method);
        c.setRequestProperty("Authorization","Bearer "+key.token);c.setRequestProperty("Accept","application/json");c.setRequestProperty("Cache-Control","no-store");
        if(!method.equals("GET"))c.setRequestProperty("If-Match",Long.toString(revision));return c;
    }
    private static String body(HttpsURLConnection c)throws IOException{
        if(c.getContentLengthLong()>MAX_WIRE)throw new IOException("Resposta acima do limite.");
        try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[8192];int n,total=0;while((n=in.read(b))!=-1){if(n==0)throw new IOException("Leitura interrompida.");total+=n;if(total>MAX_WIRE)throw new IOException("Resposta acima do limite.");out.write(b,0,n);}
            return new String(out.toByteArray(),StandardCharsets.UTF_8);
        }
    }
    private static long revision(String s)throws IOException{
        try{long n=Long.parseLong(s);if(n<1||n>MAX_REVISION)throw new NumberFormatException();return n;}catch(NumberFormatException e){throw new IOException("Revisão inválida.");}
    }
    private static Failure error(int status){
        if(status==409)return new Failure(status,"A revisão mudou. Receba o cofre antes de enviar novamente.");
        if(status==401||status==403)return new Failure(status,"O servidor não autorizou esta sessão.");
        if(status>=300&&status<400)return new Failure(status,"Redirecionamento bloqueado. Use a origem HTTPS correta.");
        if(status==429||status==503)return new Failure(status,"Servidor ocupado ou limite atingido; tente depois.");
        return new Failure(status,"Servidor de sincronização indisponível ou incompatível.");
    }
    public static Remote get(String base,NativeSyncCodec.Material key)throws Exception{
        HttpsURLConnection c=connection(base,key,"GET",0);
        try{
            int status=c.getResponseCode();if(status==404)return new Remote(0,new ArrayList<LibraryCore.Entry>());if(status!=200)throw error(status);
            Matcher m=RECEIVED.matcher(body(c));if(!m.matches())throw new IOException("Resposta do cofre inválida.");
            long rev=revision(m.group(1));NativeSyncCodec.Envelope env=new NativeSyncCodec.Envelope(1,m.group(2),m.group(3));byte[] plain=NativeSyncCodec.open(key,env);
            try{return new Remote(rev,NativeSyncCodec.unpack(plain));}finally{Arrays.fill(plain,(byte)0);}
        }finally{c.disconnect();}
    }
    public static long put(String base,NativeSyncCodec.Material key,List<LibraryCore.Entry> rows,long expected)throws Exception{
        if(expected<0||expected>=MAX_REVISION)throw new IOException("Revisão inválida.");
        byte[] plain=NativeSyncCodec.pack(rows);
        NativeSyncCodec.Envelope env;try{env=NativeSyncCodec.seal(key,plain);}finally{Arrays.fill(plain,(byte)0);}
        byte[] payload=("{\"version\":1,\"iv\":\""+env.iv+"\",\"data\":\""+env.data+"\"}").getBytes(StandardCharsets.UTF_8);
        HttpsURLConnection c=connection(base,key,"PUT",expected);
        try{
            c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");c.setFixedLengthStreamingMode(payload.length);
            try(OutputStream out=c.getOutputStream()){out.write(payload);}
            int status=c.getResponseCode();if(status!=200)throw error(status);
            Matcher m=WRITTEN.matcher(body(c));if(!m.matches())throw new IOException("Confirmação inválida; receba o cofre antes de tentar novamente.");
            long actual=revision(m.group(1));if(actual!=expected+1)throw new IOException("Revisão inesperada; receba o cofre.");return actual;
        }finally{c.disconnect();}
    }
    public static void delete(String base,NativeSyncCodec.Material key,long expected)throws Exception{
        if(expected<1||expected>MAX_REVISION)throw new IOException("Revisão inválida.");
        HttpsURLConnection c=connection(base,key,"DELETE",expected);
        try{int status=c.getResponseCode();if(status!=200)throw error(status);}finally{c.disconnect();}
    }
}
