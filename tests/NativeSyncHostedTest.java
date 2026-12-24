import br.com.ultratv.nativeapp.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.*;
/** Disposable QA: authentic HTTPS transport and native codec, no real source or user records. */
public class NativeSyncHostedTest {
 static int n;static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);n++;System.out.println("PASS PUBLIC HTTPS | "+label);}
 static void configure()throws Exception {
  // The harness may provide a trusted enterprise proxy CA. Never disable TLS or hostname checks.
  String proxy=System.getenv("HTTPS_PROXY");
  if(proxy!=null&&!proxy.isBlank()){URI u=URI.create(proxy);if(u.getHost()!=null){System.setProperty("https.proxyHost",u.getHost());System.setProperty("https.proxyPort",Integer.toString(u.getPort()>0?u.getPort():80));}}
  String ca=System.getenv("SSL_CERT_FILE");if(ca==null||ca.isBlank())return;
  KeyStore ks=KeyStore.getInstance(KeyStore.getDefaultType());ks.load(null,null);
  try(InputStream in=Files.newInputStream(Paths.get(ca))){int i=0;for(java.security.cert.Certificate c:CertificateFactory.getInstance("X.509").generateCertificates(in))ks.setCertificateEntry("trusted-"+(++i),c);}
  TrustManagerFactory tf=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());tf.init(ks);
  SSLContext ssl=SSLContext.getInstance("TLS");ssl.init(null,tf.getTrustManagers(),null);HttpsURLConnection.setDefaultSSLSocketFactory(ssl.getSocketFactory());
 }
 public static void main(String[] args)throws Exception{
  configure();String base=args.length>0?args[0]:NativeSyncHttp.DEFAULT_ORIGIN;
  String code=NativeSyncCodec.newCode();
  LibraryCore.Entry e=new LibraryCore.Entry("UltraTV synthetic QA","https://example.test/qa-cipher-only","QA","Filmes","file","qa");e.favorite=true;e.position=42000;
  List<LibraryCore.Entry> records=Collections.singletonList(e);
  try(NativeSyncCodec.Material a=NativeSyncCodec.material(code);NativeSyncCodec.Material b=NativeSyncCodec.material(code)){
   boolean created=false;
   try{
    check(NativeSyncHttp.get(base,a).revision==0,"Cofre inexistente");
    check(NativeSyncHttp.put(base,a,records,0)==1,"Primeiro cliente grava biblioteca cifrada");created=true;
    NativeSyncHttp.Remote r=NativeSyncHttp.get(base,b);
    check(r.revision==1&&r.rows.size()==1&&r.rows.get(0).url.equals(e.url)&&r.rows.get(0).favorite&&r.rows.get(0).position==e.position,"Segundo cliente decifra fonte, favoritos e progresso");
    HttpsURLConnection c=(HttpsURLConnection)new URL(base+"/api/v1/vault/"+a.id).openConnection();c.setInstanceFollowRedirects(false);c.setRequestProperty("Authorization","Bearer "+"0".repeat(64));
    try{check(c.getResponseCode()==401,"Token errado não obtém dados");}finally{c.disconnect();}
    try{NativeSyncHttp.put(base,b,records,0);throw new AssertionError("Revisão obsoleta aceita");}catch(NativeSyncHttp.Failure x){check(x.status==409,"Revisão obsoleta rejeitada");}
    ExecutorService pool=Executors.newFixedThreadPool(2);
    try{Callable<Integer> race=()->{try{NativeSyncHttp.put(base,a,records,1);return 200;}catch(NativeSyncHttp.Failure x){return x.status;}};
      List<Future<Integer>> z=pool.invokeAll(Arrays.asList(race,race));int x=z.get(0).get(),y=z.get(1).get();check(x+y==609&&x!=y,"Concorrência: somente uma gravação confirmada");}finally{pool.shutdownNow();}
    check(NativeSyncHttp.get(base,a).revision==2,"Revisão íntegra");
    NativeSyncHttp.delete(base,b,2);created=false;
    check(NativeSyncHttp.get(base,a).revision==0,"Cofre fictício removido");
   }finally{if(created){try{NativeSyncHttp.Remote r=NativeSyncHttp.get(base,a);if(r.revision>0)NativeSyncHttp.delete(base,a,r.revision);}catch(Exception cleanup){System.err.println("Limpeza pendente de cofre sintético; expiração em 30 dias.");}}}
  }
  System.out.println("TOTAL PUBLIC HTTPS "+n+" PASS");
 }
}
