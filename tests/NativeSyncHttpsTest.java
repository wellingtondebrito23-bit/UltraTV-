import br.com.ultratv.nativeapp.*;
import java.io.*;
import java.nio.file.*;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;
import java.net.URL;
public class NativeSyncHttpsTest{
 static int n;static void check(boolean v,String label){if(!v)throw new AssertionError(label);n++;System.out.println("PASS HTTPS | "+label);}
 static void trusted(String filename)throws Exception{
  KeyStore ks=KeyStore.getInstance(KeyStore.getDefaultType());ks.load(null,null);
  try(InputStream in=Files.newInputStream(Paths.get(filename))){ks.setCertificateEntry("qa",CertificateFactory.getInstance("X.509").generateCertificate(in));}
  TrustManagerFactory tf=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());tf.init(ks);
  SSLContext context=SSLContext.getInstance("TLS");context.init(null,tf.getTrustManagers(),null);
  HttpsURLConnection.setDefaultSSLSocketFactory(context.getSocketFactory());
 }
 public static void main(String[] args)throws Exception{
  String base=args[0],code=NativeSyncCodec.newCode();
  LibraryCore.Entry e=new LibraryCore.Entry("Conteúdo sintético HTTPS QA","https://example.test/synthetic","QA","Filmes","file","qa");e.favorite=true;e.position=42000;
  List<LibraryCore.Entry> rows=Collections.singletonList(e);
  try(NativeSyncCodec.Material first=NativeSyncCodec.material(code);NativeSyncCodec.Material second=NativeSyncCodec.material(code)){
   try{NativeSyncHttp.get(base,first);throw new AssertionError("Certificado desconhecido aceito");}catch(SSLHandshakeException expected){check(true,"Certificado não confiável rejeitado");}
   trusted(args[1]);
   check(NativeSyncHttp.get(base,first).revision==0,"Cofre ausente é revisão zero");
   check(NativeSyncHttp.put(base,first,rows,0)==1,"Primeiro cliente envia via TLS");
   NativeSyncHttp.Remote received=NativeSyncHttp.get(base,second);
   check(received.revision==1&&received.rows.size()==1&&received.rows.get(0).url.equals(e.url)&&received.rows.get(0).favorite&&received.rows.get(0).position==42000,"Segundo cliente recebe e decifra os registros");
   String stored=Files.readString(Paths.get(args[2],first.id+".json"));check(!stored.contains(e.name)&&!stored.contains(e.url)&&!stored.contains(code)&&!stored.contains(first.token),"Armazenamento contém ciphertext e hash, não conteúdo ou código");
   HttpsURLConnection bad=(HttpsURLConnection)new URL(base+"/api/v1/vault/"+first.id).openConnection();bad.setRequestProperty("Authorization","Bearer "+"0".repeat(64));check(bad.getResponseCode()==401,"Token incorreto rejeitado");bad.disconnect();
   try{NativeSyncHttp.put(base,second,rows,0);throw new AssertionError("Revisão antiga aceita");}catch(NativeSyncHttp.Failure x){check(x.status==409,"Revisão antiga não sobrescreve");}
   ExecutorService ex=Executors.newFixedThreadPool(2);
   try{
    Callable<Integer> race=()->{try{NativeSyncHttp.put(base,first,rows,1);return 200;}catch(NativeSyncHttp.Failure x){return x.status;}};
    List<Future<Integer>> outcomes=ex.invokeAll(Arrays.asList(race,race));int a=outcomes.get(0).get(),b=outcomes.get(1).get();
    check((a==200&&b==409)||(a==409&&b==200),"Duas gravações concorrentes: somente uma aceita");
   }finally{ex.shutdownNow();}
   check(NativeSyncHttp.get(base,first).revision==2,"Revisão mais recente íntegra");
   NativeSyncHttp.delete(base,second,2);check(NativeSyncHttp.get(base,first).revision==0&&!Files.exists(Paths.get(args[2],first.id+".json")),"Cofre sintético excluído");
  }
  System.out.println("TOTAL HTTPS "+n+" testes reais TLS aprovados.");
 }
}
