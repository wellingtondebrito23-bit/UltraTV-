import br.com.ultratv.nativeapp.PlaybackPolicy;
import br.com.ultratv.nativeapp.PlaybackPolicy.Mode;
public final class PlaybackPolicyTest {
    static int count;
    static void check(boolean ok){if(!ok)throw new AssertionError("Falha no teste "+(count+1));count++;}
    public static void main(String[] args){
        check(Mode.parse(null)==Mode.AUTO);check(Mode.parse("invalid")==Mode.AUTO);check(Mode.parse("ECONOMY")==Mode.ECONOMY);
        PlaybackPolicy a=PlaybackPolicy.of(Mode.AUTO,false,false);
        check(a.height==Integer.MAX_VALUE&&a.bitrate==Integer.MAX_VALUE&&a.targetBytes==-1);
        PlaybackPolicy b=PlaybackPolicy.of(Mode.BALANCED,false,false);
        check(b.width==1920&&b.height==1080&&b.bitrate==6000000);
        PlaybackPolicy e=PlaybackPolicy.of(Mode.ECONOMY,false,false);
        check(e.width==854&&e.height==480&&e.bitrate==1200000);
        check(e.targetBytes==24*1024*1024);
        PlaybackPolicy l=PlaybackPolicy.of(Mode.AUTO,true,false);
        check(l.height==720&&l.bitrate==3000000&&l.targetBytes==24*1024*1024);
        PlaybackPolicy m=PlaybackPolicy.of(Mode.AUTO,false,true);
        check(m.height==720&&m.targetBytes==16*1024*1024);
        check(PlaybackPolicy.of(Mode.ECONOMY,true,true).height==480);
        check(PlaybackPolicy.of(null,false,false).height==Integer.MAX_VALUE);
        check(Mode.parse("QUICK")==Mode.QUICK);
        PlaybackPolicy quick=PlaybackPolicy.of(Mode.QUICK,false,false);
        check(quick.startMs==750&&quick.rebufferMs==a.rebufferMs&&quick.height==1080);
        check(PlaybackPolicy.of(Mode.QUICK,true,false).startMs==1000);
        check(PlaybackPolicy.of(Mode.AUTO,false,false).startMs==1500);
        check(PlaybackPolicy.of(Mode.QUICK,false,true).startMs==1500);
        check(PlaybackPolicy.of(Mode.QUICK,false,false,true).startMs==750);
        for(Mode mode:Mode.values())for(boolean low:new boolean[]{true,false})for(boolean multi:new boolean[]{true,false}){
            PlaybackPolicy p=PlaybackPolicy.of(mode,low,multi);
            check(p.maxMs>=p.minMs&&p.minMs>=p.startMs&&p.minMs>=p.rebufferMs&&p.startMs>0);
        }
        check(PlaybackPolicy.videoLabel(1920,1080,5_000_000).equals("1920 × 1080 • 5000 kbps"));
        check(PlaybackPolicy.videoLabel(-1,-1,-1).equals("Não disponível"));
        check(PlaybackPolicy.bufferSeconds(-100)==0&&PlaybackPolicy.bufferSeconds(5900)==5);
        System.out.println("PlaybackPolicy: "+count+"/"+count+" PASS");
    }
}
