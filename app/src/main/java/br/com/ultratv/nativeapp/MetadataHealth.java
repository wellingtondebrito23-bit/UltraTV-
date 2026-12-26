package br.com.ultratv.nativeapp;

import org.json.JSONObject;

/** Provider diagnostics; never return a credential, URL, or raw response body. */
final class MetadataHealth {
    enum State {
        VERIFIED("Conexão TMDB confirmada."),
        INVALID_FORMAT("Informe o token de leitura da API TMDB."),
        UNAUTHORIZED("Token não autorizado. Confira a credencial na sua conta TMDB."),
        RATE_LIMITED("Limite temporário do TMDB. Aguarde antes de tentar novamente."),
        OFFLINE("Não foi possível conectar ao TMDB. Confira a internet e tente novamente."),
        SERVICE("O TMDB está indisponível ou retornou uma resposta inesperada."),
        STORAGE("Não foi possível proteger a credencial neste aparelho."),
        INACTIVE("Integração desativada."),
        CANCELLED("Verificação cancelada.");
        final String message;
        State(String message){this.message=message;}
    }
    private MetadataHealth(){}
    static String normalizeToken(String input){
        String t=input==null?"":input.trim();
        if(t.regionMatches(true,0,"Bearer ",0,7))t=t.substring(7).trim();
        return t.matches("[A-Za-z0-9._-]{30,600}")?t:null;
    }
    static State http(int status){
        if(status==200)return State.VERIFIED;
        if(status==401||status==403)return State.UNAUTHORIZED;
        if(status==429)return State.RATE_LIMITED;
        return State.SERVICE;
    }
    // Keep a conservative minimum, but respect a larger Retry-After (up to a day).
    static long retryMillis(String header){
        long seconds=60;
        try{seconds=Math.max(60,Math.min(86400,Long.parseLong(header)));}catch(Exception ignored){}
        return seconds*1000;
    }
    static int providerId(String input){
        if(input==null||!input.trim().matches("[1-9][0-9]{0,8}"))return -1;
        try{return Integer.parseInt(input.trim());}catch(NumberFormatException e){return -1;}
    }
    static String confirmationLabel(JSONObject detail,boolean tv,int id){
        if(detail==null||id<=0||detail.optInt("id",0)!=id||detail.optBoolean("adult",false))return null;
        String title=detail.optString(tv?"name":"title").trim();
        if(title.isEmpty()||"null".equalsIgnoreCase(title)||title.length()>240||title.matches("(?s).*\\p{Cntrl}.*"))return null;
        String date=detail.optString(tv?"first_air_date":"release_date");
        return title+(date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")?" ("+date.substring(0,4)+")":"")+" • "+(tv?"Série":"Filme")+" • TMDB "+id;
    }
    static boolean configurationValid(JSONObject response){
        JSONObject images=response==null?null:response.optJSONObject("images");
        if(images==null||!"https://image.tmdb.org/t/p/".equals(images.optString("secure_base_url")))return false;
        org.json.JSONArray sizes=images.optJSONArray("poster_sizes");
        if(sizes==null)return false;
        for(int i=0;i<sizes.length();i++)if("w342".equals(sizes.optString(i)))return true;
        return false;
    }
    static final class Coverage {
        final long total,matched,posters,unmatched;
        Coverage(long total,long matched,long posters,long unmatched){
            if(total<0||matched<0||posters<0||unmatched<0||matched>total||posters>matched||unmatched!=total-matched)throw new IllegalArgumentException("Contagens inválidas");
            this.total=total;this.matched=matched;this.posters=posters;this.unmatched=unmatched;
        }
        long missingPoster(){return matched-posters;}
    }
}
