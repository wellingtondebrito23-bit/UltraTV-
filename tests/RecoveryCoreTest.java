import br.com.ultratv.nativeapp.RecoveryCore;
import static br.com.ultratv.nativeapp.RecoveryCore.*;
public final class RecoveryCoreTest {
    static int count;
    static void check(boolean b,String name){if(!b)throw new AssertionError(name);count++;System.out.println("PASS RECOVERY | "+name);}
    public static void main(String[] args){
        check(classify(true,503,true,false,false)==Issue.CERTIFICATE,"TLS tem prioridade");
        for(int status:new int[]{401,403,407})check(classify(false,status,true,false,false)==Issue.AUTH,"HTTP "+status+" sem retentativa");
        for(int status:new int[]{404,410})check(classify(false,status,true,false,false)==Issue.MISSING,"HTTP "+status+" fonte ausente");
        check(classify(false,429,true,false,false)==Issue.RATE_LIMIT,"429 não gera martelamento");
        for(int status:new int[]{408,500,502,503,504})check(classify(false,status,false,false,false)==Issue.SERVER,"HTTP "+status+" temporário");
        check(classify(false,400,true,false,false)==Issue.UNKNOWN,"HTTP 400 não repetido");
        check(classify(false,0,false,false,true)==Issue.FORMAT,"Formato não suportado");
        check(classify(false,0,true,false,false)==Issue.NETWORK,"Erro de rede recuperável");
        check(classify(false,0,false,true,false)==Issue.LIVE_WINDOW,"Janela ao vivo recuperável");
        check(classify(false,0,false,false,false)==Issue.UNKNOWN,"Erro incerto não repetido");
        check(delay(0)==2000&&delay(1)==5000&&delay(2)==10000&&delay(3)<0&&delay(-1)<0,"Três tentativas e backoff");
        check(resume(3500,9000,false,false)==3500,"VOD conserva posição");
        check(resume(3500,9000,true,false)==0,"Ao vivo retorna à janela atual");
        check(resume(8900,9000,false,false)==0&&resume(400,9000,false,true)==0,"Fim reinicia de forma explícita");
        check(resume(3000,-1,false,false)==3000&&resume(-1,20,false,false)==0,"Duração desconhecida e posição inválida");
        Watch w=new Watch(0,0);
        check(!w.observe(14999,0,true,true,false)&&w.observe(15000,0,true,true,false),"Detecta bloqueio após 15 s");
        check(!w.observe(30000,0,false,true,false)&&!w.observe(44999,0,true,true,false),"Pausa cancela relógio");
        check(!w.observe(50000,0,true,false,false)&&!w.observe(64999,0,true,true,false),"Supressão não proíbe áudio nem reconecta");
        w.reset(0,0);for(int i=1;i<=16;i++)w.observe(i*2000,i*2000,true,true,true);
        check(w.recovered(32000),"30 s contínuos autorizam novo orçamento");
        w.observe(34000,32000,true,true,false);
        check(!w.recovered(34000),"Estagnação interrompe período saudável");
        w.observe(200,0,true,true,false);check(!w.observe(14000,0,true,true,false),"Relógio regressivo não produz tempestade");
        check(!Issue.AUTH.retry&&!Issue.CERTIFICATE.retry&&!Issue.FORMAT.retry&&Issue.NETWORK.retry,"Classes permanentes não repetidas");
        System.out.println("TOTAL "+count+" testes RECOVERY PASS");
    }
}
