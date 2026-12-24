import br.com.ultratv.nativeapp.PlayerExperienceCore;
import br.com.ultratv.nativeapp.PlaybackPolicy;
public final class PlayerExperienceTest{
 static int n; static void check(boolean b){if(!b)throw new AssertionError("Player 2.0 "+(n+1));n++;}
 public static void main(String[] args){
  check(PlayerExperienceCore.image(null)==PlayerExperienceCore.Image.FIT);
  check(PlayerExperienceCore.image("ZOOM")==PlayerExperienceCore.Image.ZOOM);
  check(PlayerExperienceCore.captions("invalid")==PlayerExperienceCore.Captions.SYSTEM);
  check(PlayerExperienceCore.captionSize(PlayerExperienceCore.Captions.LARGE)>PlayerExperienceCore.captionSize(PlayerExperienceCore.Captions.SMALL));
  check(PlayerExperienceCore.speed(5f)==1f);check(PlayerExperienceCore.speed(1.5f)==1.5f);
  check(PlayerExperienceCore.seek(3000,99000,-10000)==0);check(PlayerExperienceCore.seek(95000,99000,10000)==99000);
  check(PlayerExperienceCore.seek(20,100,Long.MAX_VALUE)==100);check(PlayerExperienceCore.seek(20,100,Long.MIN_VALUE)==0);
  check(PlayerExperienceCore.adjusted(.5f,100,100,.05f)==1f);check(PlayerExperienceCore.adjusted(.5f,-100,100,.05f)==.05f);
  check(PlayerExperienceCore.autoNext(true,true,false,true,true));check(!PlayerExperienceCore.autoNext(false,true,false,true,true));check(!PlayerExperienceCore.autoNext(true,true,true,true,true));check(!PlayerExperienceCore.autoNext(true,false,false,true,true));check(!PlayerExperienceCore.autoNext(true,true,false,false,true));check(!PlayerExperienceCore.autoNext(true,true,false,true,false));
  for(PlaybackPolicy.Mode m:PlaybackPolicy.Mode.values())for(boolean low:new boolean[]{false,true}){
   PlaybackPolicy live=PlaybackPolicy.of(m,low,false,true),vod=PlaybackPolicy.of(m,low,false,false);
   check((m==PlaybackPolicy.Mode.QUICK?live.startMs<=vod.startMs:live.startMs<vod.startMs)&&live.maxMs<=vod.maxMs&&live.minMs>=live.rebufferMs);
   check(live.height==vod.height&&live.bitrate==vod.bitrate);
  }
  System.out.println("TOTAL "+n+" testes PLAYER EXPERIENCE PASS");
 }
}
