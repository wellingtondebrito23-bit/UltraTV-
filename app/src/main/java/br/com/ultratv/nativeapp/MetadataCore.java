package br.com.ultratv.nativeapp;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.*;
import org.json.*;

/** Strict matching. Ambiguous names deliberately retain their local placeholder. */
final class MetadataCore {
    private static final Pattern YEAR=Pattern.compile("(?s)^(.*?)\\s*[(\\[]((?:19|20)\\d{2})[)\\]]\\s*$");
    static final class Query {
        final String title,year;final boolean tv;
        Query(String name,boolean tv){
            String n=name==null?"":name.trim();
            // Known presentation tags from supported playlist imports; preserve all other titles.
            n=n.replaceAll("(?iu)(?:\\s*\\[(?:L|DUB|DUBLADO|LEG|HDR|DV|HYBRID|LANÇAMENTO|CINEMA)\\])+$","").trim();
            if(n.contains("://")||n.contains("@")||n.contains("\\")||n.length()>240)n="";
            Matcher m=YEAR.matcher(n);
            boolean found=m.matches();title=found?m.group(1).trim():n;year=found?m.group(2):"";this.tv=tv;
        }
        String key(){return (tv?"tv":"movie")+"|"+normal(title)+"|"+year;}
    }
    static String normal(String s){return Normalizer.normalize(s==null?"":s,Normalizer.Form.NFD).replaceAll("\\p{M}","").toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+"," ").trim();}
    static JSONObject match(Query q,JSONObject response){
        JSONArray rows=response.optJSONArray("results");if(rows==null||q.title.isEmpty())return null;
        // A truncated result set may conceal another exact match.
        if(response.optInt("total_pages",1)>1)return null;
        JSONObject result=null;String wanted=normal(q.title);
        for(int i=0;i<rows.length();i++){
            JSONObject item=rows.optJSONObject(i);if(item==null||item.optBoolean("adult",false)||item.optInt("id",0)<=0)continue;
            String title=item.optString(q.tv?"name":"title"),original=item.optString(q.tv?"original_name":"original_title");
            String date=item.optString(q.tv?"first_air_date":"release_date");
            if(!wanted.equals(normal(title))&&!wanted.equals(normal(original)))continue;
            if(!q.year.isEmpty()&&!date.startsWith(q.year+"-"))continue;
            if(result!=null&&result.optInt("id")!=item.optInt("id"))return null;
            result=item;
        }
        return result;
    }
    static boolean posterPath(String path){return path!=null&&path.matches("/[A-Za-z0-9_-]{1,160}\\.(jpg|png|webp)");}
    static String description(JSONObject o,boolean tv){
        StringBuilder s=new StringBuilder();
        String date=o.optString(tv?"first_air_date":"release_date");if(date.matches("\\d{4}-\\d{2}-\\d{2}"))s.append(date,0,4);
        double rating=o.optDouble("vote_average",0);if(o.optInt("vote_count",0)>0&&rating>0&&rating<=10){if(s.length()>0)s.append(" · ");s.append(String.format(Locale.ROOT,"TMDB %.1f/10",rating));}
        int runtime=o.optInt("runtime",0);if(runtime>0){if(s.length()>0)s.append(" · ");s.append(runtime).append(" min");}
        JSONArray genres=o.optJSONArray("genres");if(genres!=null){StringBuilder g=new StringBuilder();for(int i=0;i<genres.length();i++){JSONObject x=genres.optJSONObject(i);if(x==null)continue;String name=x.optString("name").trim();if(name.isEmpty())continue;if(g.length()>0)g.append(", ");g.append(name);}if(g.length()>0){if(s.length()>0)s.append("\n");s.append(g);}}
        String plot=o.optString("overview").trim();if(plot.length()>2200)plot=plot.substring(0,2200);if(!plot.isEmpty()){if(s.length()>0)s.append("\n\n");s.append(plot);}
        return s.length()==0?"Informações ainda indisponíveis no TMDB.":s.toString();
    }
}
