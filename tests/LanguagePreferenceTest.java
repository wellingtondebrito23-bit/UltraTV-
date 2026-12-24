import br.com.ultratv.nativeapp.LanguagePreferenceCore;
import br.com.ultratv.nativeapp.OfficialRefreshCore;
public class LanguagePreferenceTest{
    static int n;
    static void check(boolean result,String label){if(!result)throw new AssertionError(label);n++;System.out.println("PASS | "+label);}
    public static void main(String[] args){
        check(LanguagePreferenceCore.normalize("pt",false).equals("pt"),"Português preservado");
        check(LanguagePreferenceCore.normalize("off",false).equals("auto"),"Áudio não pode ser desligado pelo idioma");
        check(LanguagePreferenceCore.disabled("off"),"Legendas desativáveis");
        check(LanguagePreferenceCore.language("off",true)==null,"Sem idioma forçado ao desligar legendas");
        check(LanguagePreferenceCore.language("auto",false)==null,"Automático sem idioma forçado");
        check(LanguagePreferenceCore.normalize("invalid",false).equals("auto"),"Entrada inválida volta ao automático");
        check(LanguagePreferenceCore.index("off",true)==LanguagePreferenceCore.codes(true).length-1,"Escolha de legenda preservada");
        check(LanguagePreferenceCore.codes(false).length==LanguagePreferenceCore.labels(false).length,"Áudio labels e códigos alinhados");
        check(LanguagePreferenceCore.codes(true).length==LanguagePreferenceCore.labels(true).length,"Legenda labels e códigos alinhados");
        long now=1000000000, prior=now-OfficialRefreshCore.RETRY_MS;
        check(OfficialRefreshCore.due(true,prior,now,true,true,true,false,true),"Falha permite nova consulta após uma hora");
        check(!OfficialRefreshCore.due(true,prior+1,now,true,true,true,false,true),"Falha não cria loop");
        check(!OfficialRefreshCore.due(true,prior,now,false,true,true,false,true),"Sucesso mantém intervalo diário");
        check(!OfficialRefreshCore.due(true,prior,now,true,false,true,false,true),"Sem consulta em segundo plano");
        check(!OfficialRefreshCore.due(true,prior,now,true,true,false,false,true),"Sem consulta durante reprodução");
        check(!OfficialRefreshCore.due(true,prior,now,true,true,true,true,true),"Sem consulta com revisão pendente");
        System.out.println("TOTAL "+n+" verificações de idioma e consulta PASS");
    }
}
