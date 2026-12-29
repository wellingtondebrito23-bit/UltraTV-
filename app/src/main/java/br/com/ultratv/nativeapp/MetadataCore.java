package br.com.ultratv.nativeapp;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** Exact, bounded matching. Never choose an ambiguous work by popularity. */
final class MetadataCore {
    static final int MAX_PAGES=4;
    private static final Pattern YEAR=Pattern.compile("(?s)^(.*?)\\s*[(\\[]((?:19|20)\\d{2})[)\\]]\\s*$");
    private static final String TAG="(?:L|DUB|DUBLADO|LEG|LEGENDADO|DUAL|DUAL AUDIO|HDR|HDR10|DV|HYBRID|LANÇAMENTO|CINEMA|4K|UHD|FHD|HD|SD|1080P|720P|2160P)";
    static final class Query {
        final String title,year,identity;final boolean tv;
        Query(String name,boolean tv){this(name,tv,null);}
        Query(String name,boolean tv,String identity){
            this.identity=identity!=null&&identity.matches("[a-f0-9]{64}")?identity:"";
            String n=name==null?"":name.trim();
            // Only strip explicitly delimited, known presentation tags at the end.
            n=n.replaceAll("(?iu)(?:\\s*(?:\\["+TAG+"\\]|\\("+TAG+"\\)))+$","").trim();
            if(n.contains("://")||n.contains("@")||n.contains("\\")||n.contains("/")||n.length()>240||n.matches("(?s).*\\p{Cntrl}.*"))n="";
            Matcher m=YEAR.matcher(n);
            boolean found=m.matches();title=found?m.group(1).trim():n;year=found?m.group(2):"";this.tv=tv;
        }
        String key(){return (tv?"tv":"movie")+"|"+normal(title)+"|"+year;}
        String metadataKey(){return identity.isEmpty()?key():key()+"|"+identity;}
        boolean canLink(){return !identity.isEmpty()&&!title.isEmpty();}
    }
    static String normal(String s){return Normalizer.normalize(s==null?"":s,Normalizer.Form.NFD).replaceAll("\\p{M}","").toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+"," ").trim();}
    static int pages(JSONObject response){return response==null?-1:response.optInt("total_pages",-1);}
    enum SearchState { MATCH, NO_MATCH, AMBIGUOUS, TOO_BROAD, INCOMPLETE }
    static final class Search {
        final SearchState state;final JSONObject item;
        Search(SearchState state,JSONObject item){this.state=state;this.item=item;}
    }
    private static Search outcome(SearchState state){return new Search(state,null);}
    // Android org.json may turn explicit JSON null into the string "null".
    static String clean(JSONObject item,String key){
        if(item==null)return "";
        String value=item.optString(key,"").trim();
        return "null".equalsIgnoreCase(value)?"":value;
    }
    static JSONObject match(Query q,JSONObject response){return match(q,Collections.singletonList(response));}
    static JSONObject match(Query q,List<JSONObject> responses){return search(q,responses).item;}
    static Search search(Query q,List<JSONObject> responses){
        if(q==null||normal(q.title).isEmpty()||responses==null||responses.isEmpty())return outcome(SearchState.INCOMPLETE);
        JSONObject first=responses.get(0);int count=pages(first);
        if(count==0&&responses.size()==1&&first.optInt("page",-1)==1&&first.optInt("total_results",-1)==0){
            JSONArray empty=first.optJSONArray("results");
            if(empty!=null&&empty.length()==0)return outcome(SearchState.NO_MATCH);
        }
        if(count>MAX_PAGES)return outcome(SearchState.TOO_BROAD);
        if(count<1||responses.size()!=count)return outcome(SearchState.INCOMPLETE);
        JSONObject result=null;boolean ambiguous=false;String wanted=normal(q.title);
        for(int p=0;p<count;p++){
            JSONObject page=responses.get(p);if(page==null||pages(page)!=count||page.optInt("page",-1)!=p+1)return outcome(SearchState.INCOMPLETE);
            JSONArray rows=page.optJSONArray("results");if(rows==null||rows.length()==0&&(count!=1||page.optInt("total_results",-1)!=0))return outcome(SearchState.INCOMPLETE);
            for(int i=0;i<rows.length();i++){
                JSONObject item=rows.optJSONObject(i);if(item==null||item.optInt("id",0)<=0)return outcome(SearchState.INCOMPLETE);
                if(item.optBoolean("adult",false))continue;
                String title=clean(item,q.tv?"name":"title"),original=clean(item,q.tv?"original_name":"original_title");
                String date=clean(item,q.tv?"first_air_date":"release_date");
                if(!wanted.equals(normal(title))&&!wanted.equals(normal(original)))continue;
                if(!q.year.isEmpty()&&!date.startsWith(q.year+"-"))continue;
                if(result!=null&&result.optInt("id")!=item.optInt("id"))ambiguous=true;
                result=item;
            }
        }
        return ambiguous?outcome(SearchState.AMBIGUOUS):result==null?outcome(SearchState.NO_MATCH):new Search(SearchState.MATCH,result);
    }
    // Cached artwork may only be reused for a confirmed identical positive provider ID.
    static boolean sameProvider(int previous,int selected){return previous>0&&previous==selected;}
    static boolean posterPath(String path){return path!=null&&path.matches("/[A-Za-z0-9_-]{1,160}\\.(jpg|png|webp)");}
    static boolean trailerKey(String key){return key!=null&&key.matches("[A-Za-z0-9_-]{11}");}
    /** Prefer Brazilian Portuguese, then Portuguese and English. Only provider-marked official trailers. */
    static String officialTrailer(JSONObject details){
        JSONObject videos=details.optJSONObject("videos");JSONArray list=videos==null?null:videos.optJSONArray("results");
        if(list==null)return "";String best="";int score=-1;
        for(int i=0;i<list.length();i++){
            JSONObject v=list.optJSONObject(i);if(v==null||!v.optBoolean("official",false)||!"YouTube".equals(v.optString("site"))||!"Trailer".equals(v.optString("type")))continue;
            String key=v.optString("key");if(!trailerKey(key))continue;
            String language=v.optString("iso_639_1"),region=v.optString("iso_3166_1");
            int rank="pt".equals(language)?("BR".equals(region)?30:20):"en".equals(language)?10:0;
            if(rank>score){score=rank;best=key;}
        }
        return best;
    }
    static String description(JSONObject o,boolean tv){return description(o,tv,null);}
    static String description(JSONObject o,boolean tv,JSONObject fallback){
        StringBuilder s=new StringBuilder();
        String date=o.optString(tv?"first_air_date":"release_date");if(date.matches("\\d{4}-\\d{2}-\\d{2}"))s.append(date,0,4);
        double rating=o.optDouble("vote_average",0);if(o.optInt("vote_count",0)>0&&rating>0&&rating<=10)part(s,String.format(Locale.ROOT,"TMDB %.1f/10",rating));
        int runtime=o.optInt("runtime",0);if(tv){JSONArray times=o.optJSONArray("episode_run_time");if(times!=null)runtime=times.optInt(0,0);}
        if(runtime>0&&runtime<=1440)part(s,runtime+" min"+(tv?"/ep.":""));
        if(tv){int seasons=o.optInt("number_of_seasons"),episodes=o.optInt("number_of_episodes");if(seasons>0)part(s,seasons+" temporadas");if(episodes>0)part(s,episodes+" episódios");}
        JSONArray genres=o.optJSONArray("genres");if(genres!=null){StringBuilder g=new StringBuilder();for(int i=0;i<Math.min(10,genres.length());i++){JSONObject x=genres.optJSONObject(i);if(x!=null&&!clean(x,"name").isEmpty()){if(g.length()>0)g.append(", ");g.append(clean(x,"name"));}}if(g.length()>0)line(s,g.toString());}
        JSONObject credits=o.optJSONObject("credits");JSONArray cast=credits==null?null:credits.optJSONArray("cast");
        if(cast!=null){StringBuilder actors=new StringBuilder();for(int i=0;i<Math.min(5,cast.length());i++){JSONObject x=cast.optJSONObject(i);if(x!=null&&!clean(x,"name").isEmpty()){if(actors.length()>0)actors.append(", ");actors.append(clean(x,"name"));}}if(actors.length()>0)line(s,"Elenco: "+actors);}
        String plot=clean(o,"overview");boolean english=false;
        if(plot.isEmpty()&&fallback!=null){plot=clean(fallback,"overview");english=!plot.isEmpty();}
        if(plot.length()>2200)plot=plot.substring(0,2200);if(!plot.isEmpty())line(s,(english?"Sinopse em inglês: ":"")+plot);
        return s.length()==0?"Informações ainda indisponíveis no TMDB.":s.toString();
    }
    private static void part(StringBuilder s,String value){if(s.length()>0)s.append(" · ");s.append(value);}
    private static void line(StringBuilder s,String value){if(s.length()>0)s.append("\n\n");s.append(value);}
}
