package br.com.ultratv.nativeapp;

import java.net.URI;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;

/** Pure Java rules; no Android dependency and no external network. */
public final class LibraryCore {
    private LibraryCore() {}
    public static final String OFFICIAL_BR="https://www.m3u.cl/lista/BR.m3u";
    public static final int MAX_BYTES = 10_000_000, MAX_ITEMS = 10_000;
    public static final class Entry {
        public final String name, url, group, category, format, batch;
        public String tvgId;
        public boolean favorite;
        public long position;
        public long lastPlayed; // Local encrypted viewing history; not exported or synchronized.
        public long lastDuration; // Last known real duration in milliseconds, local only.
        public Entry(String name, String url, String group, String category, String format, String batch) {
            this(name,url,group,category,format,batch,"");
        }
        public Entry(String name,String url,String group,String category,String format,String batch,String tvgId){
            this.name=name; this.url=url; this.group=group; this.category=category; this.format=format; this.batch=batch;this.tvgId=truncate(tvgId==null?"":tvgId.trim(),200);
        }
    }
    public static String normalize(String value) {
        return Normalizer.normalize(value==null?"":value, Normalizer.Form.NFD)
            .replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT).trim();
    }
    public static String source(String raw, String base) {
        try {
            if(raw==null || raw.length()>8192 || raw.matches("(?s).*\\s.*")) return null;
            URI uri = new URI(raw);
            if(!uri.isAbsolute() && base!=null) uri = new URI(base).resolve(uri);
            String scheme=uri.getScheme();
            if(scheme==null || (!scheme.equalsIgnoreCase("https")&&!scheme.equalsIgnoreCase("http"))
                    || uri.getHost()==null || uri.getUserInfo()!=null || uri.getPort()>65535) return null;
            return uri.normalize().toASCIIString();
        } catch(Exception ex) { return null; }
    }
    public static boolean cleartext(String url) {
        try { return "http".equalsIgnoreCase(new URI(url).getScheme()); } catch(Exception ex){return false;}
    }
    public static boolean permitted(String url, boolean allowHttp) {
        return source(url,null)!=null && (!cleartext(url)||allowHttp);
    }
    public static String category(String group, String name) {
        String s=normalize(group), n=normalize(name);
        if(s.matches(".*(esport|sport).*")&&!s.matches(".*(filme|movie|cinema).*")) return "Esportes";
        if(s.matches(".*radio.*")||s.matches(".*musica.*")&&!s.matches(".*(filme|movie|cinema|serie).*")) return "Rádios";
        if(s.matches(".*(dorama|[kctj][ -]?drama|drama coreano|drama asiatico).*")||n.matches(".*\\b(dorama|[kctj][ -]?drama)\\b.*")) return "Doramas";
        if(s.matches(".*(anime|anim[eé]s|otaku).*") || n.matches(".*\\banime[s]?\\b.*")) return "Animes";
        if(s.matches(".*(infantil|kids|desenho|cartoon|animacion|animacao).*")) return "Infantil";
        if(s.matches(".*(serie|series|episodio|temporada).*") || n.matches(".*\\b[sStT]\\d{1,3}\\s*[eE]\\d{1,4}\\b.*")) return "Séries";
        if(s.matches(".*(filme|movie|cinema|vod).*")) return "Filmes";
        if(s.matches(".*(canal|tv|live).*")) return "TV ao vivo";
        return "A revisar";
    }
    public static String format(String url) {
        try { String p=new URI(url).getPath().toLowerCase(Locale.ROOT);
            return p.endsWith(".m3u8")?"hls":p.endsWith(".mpd")?"dash":"auto";
        } catch(Exception ex){return "auto";}
    }
    private static String attr(String line,String key) {
        Matcher m=Pattern.compile("(?:^|\\s)"+Pattern.quote(key)+"=(?:\"([^\"]*)\"|'([^']*)')",Pattern.CASE_INSENSITIVE).matcher(line);
        return m.find()?(m.group(1)!=null?m.group(1):m.group(2)):"";
    }
    private static String title(String line) {
        boolean quoted=false;
        for(int i=0;i<line.length();i++){char c=line.charAt(i);if(c=='"')quoted=!quoted;else if(c==','&&!quoted)return line.substring(i+1).trim();}
        return "";
    }
    // SESSION-DATA may occur in an ordinary M3U catalog; real segment/variant directives still identify HLS.
    static boolean hlsDirective(String line){return line.startsWith("#EXT-X-")&&!line.startsWith("#EXT-X-SESSION-DATA:");}
    public static List<Entry> parse(String text, String base) {
        if(text==null || text.length()>MAX_BYTES) throw new IllegalArgumentException("Lista excede o limite de 10 MB.");
        String[] lines=text.replaceFirst("^\\uFEFF","").split("\\r?\\n",-1);
        int begin=0;while(begin<lines.length&&lines[begin].trim().isEmpty())begin++;
        if(begin==lines.length||!lines[begin].trim().matches("(?i)#EXTM3U(?:\\s.*)?"))
            throw new IllegalArgumentException("Lista M3U inválida.");
        for(String line:lines)if(hlsDirective(line.trim())){
            String safe=source(base,null);
            if(safe==null||cleartext(safe))throw new IllegalArgumentException("Manifesto HLS: informe o endereço HTTPS, não seus segmentos.");
            return Collections.singletonList(new Entry("Transmissão HLS",safe,"","A revisar","hls",UUID.randomUUID().toString()));
        }
        List<Entry> result=new ArrayList<>();String name="",group="",tvg="",tvgId="",batch=UUID.randomUUID().toString();int count=0;
        for(int i=begin+1;i<lines.length;i++){
            String l=lines[i].trim();if(l.isEmpty())continue;
            if(l.startsWith("#EXTINF:")){name=title(l);group=attr(l,"group-title");tvg=attr(l,"tvg-name");tvgId=attr(l,"tvg-id");continue;}
            if(l.startsWith("#EXTGRP:")){group=l.substring(8).trim();continue;}
            if(l.startsWith("#"))continue;
            if(++count>MAX_ITEMS)throw new IllegalArgumentException("Limite de 10.000 fontes por lista.");
            String u=source(l,base);
            if(u!=null){
                String label=name.isEmpty()?(tvg.isEmpty()?"Transmissão "+(result.size()+1):tvg):name;
                String cat=category(group,label);if(cat.equals("A revisar")&&!tvgId.trim().isEmpty())cat="TV ao vivo";
                result.add(new Entry(truncate(label,200),u,truncate(group,120),cat,format(u),batch,tvgId));
            }
            name="";group="";tvg="";tvgId="";
        }
        if(result.isEmpty())throw new IllegalArgumentException("Nenhuma fonte HTTP/HTTPS válida.");
        return result;
    }
    public static List<Entry> officialBrazil(String text,String finalUrl){
        List<Entry> parsed=parse(text,finalUrl),result=new ArrayList<>();
        for(Entry e:parsed){
            if(!permitted(e.url,false)||"Transmissão HLS".equals(e.name))continue;
            String category=e.category;
            if(Arrays.asList("A revisar","Filmes","Séries","Doramas").contains(category))category="TV ao vivo";
            // "Música" in the country's TV playlist is not proof that a source is audio-only.
            if(category.equals("Rádios")&&!normalize(e.group+" "+e.name).matches(".*(radio|\\bfm\\b).*"))category="TV ao vivo";
            result.add(new Entry(e.name,e.url,e.group,category,e.format,"m3ucl-br",e.tvgId));
        }
        return result;
    }
    public static boolean officialProviderUrl(String raw){
        try{URI u=new URI(raw);return permitted(raw,false)&&u.getFragment()==null&&(u.getPort()==-1||u.getPort()==443)&&
            ("m3u.cl".equalsIgnoreCase(u.getHost())||"www.m3u.cl".equalsIgnoreCase(u.getHost()));}catch(Exception e){return false;}
    }
    public static String truncate(String v,int max){return v.length()>max?v.substring(0,max):v;}
    public static final class Plan {
        public final List<Entry> fresh; public final int duplicates, http;
        Plan(List<Entry> fresh,int duplicates,int http){this.fresh=fresh;this.duplicates=duplicates;this.http=http;}
    }
    public static Plan plan(List<Entry> existing,List<Entry> incoming) {
        Set<String> urls=new HashSet<>();for(Entry e:existing)urls.add(source(e.url,null));
        List<Entry> fresh=new ArrayList<>();int duplicates=0,http=0;
        for(Entry e:incoming){String u=source(e.url,null);if(u==null)continue;if(!urls.add(u)){duplicates++;continue;}fresh.add(e);if(cleartext(u))http++;}
        return new Plan(fresh,duplicates,http);
    }
    public static List<Entry> search(List<Entry> entries,String group,String query) {
        String[] words=normalize(query).split("\\s+");List<Entry> out=new ArrayList<>();
        for(Entry e:entries){
            if("Favoritos".equals(group)&&!e.favorite || "Continuar".equals(group)&&e.position<=0)continue;
            if(!Arrays.asList("Todos","Favoritos","Continuar").contains(group)&&!(group.equals("TV ao vivo")?live(e):group.equals(e.category)))continue;
            String text=normalize(e.name+" "+e.group+" "+e.category);boolean ok=true;
            for(String term:words)if(!text.contains(term)){ok=false;break;}
            if(ok)out.add(e);
        }
        return out;
    }
    public static boolean live(Entry e){
        return e.category.equals("TV ao vivo")||("m3ucl-br".equals(e.batch)&&!e.category.equals("Rádios"))||(!e.tvgId.isEmpty()&&(e.category.equals("Esportes")||e.category.equals("Infantil")||e.category.equals("Animes")));
    }
    public static List<Entry> organizeChannels(List<Entry> input,String group,boolean favoritesFirst){
        ArrayList<Entry> out=new ArrayList<>();
        for(Entry e:input)if(live(e)&&(group==null||group.equals(e.group)))out.add(e);
        Map<Entry,String> sortNames=new IdentityHashMap<>();for(Entry e:out)sortNames.put(e,normalize(e.name));
        Comparator<Entry> byName=(a,b)->{if(favoritesFirst&&a.favorite!=b.favorite)return a.favorite?-1:1;int cmp=sortNames.get(a).compareTo(sortNames.get(b));return cmp!=0?cmp:a.name.compareTo(b.name);};
        Collections.sort(out,byName);return out;
    }
    // Periodic persistence is throttled; lifecycle/explicit stop forces the last meaningful position.
    public static boolean shouldSavePosition(long position,long duration,long lastSaved,boolean force){
        if(position<1000||duration<=0||position>=duration-1000||position==lastSaved)return false;
        return force||lastSaved<0&&position>=5000||lastSaved>=0&&Math.abs(position-lastSaved)>=5000;
    }
    public static Entry featured(List<Entry> entries){
        Entry candidate=null;
        for(Entry e:entries){if(!permitted(e.url,false))continue;if(candidate==null||e.position>0&&candidate.position<=0)candidate=e;}
        return candidate;
    }
    public static Entry nextEpisode(Entry current,List<Entry> entries){return SeriesCore.next(current,entries);}
}
