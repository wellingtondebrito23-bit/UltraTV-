package br.com.ultratv.nativeapp;
/** Display-only labels; never mutates source metadata, keys or search. */
public final class CatalogPresentation {
    private CatalogPresentation(){}
    public static String category(String value){
        if("Infantil".equals(value))return "Desenhos";
        if("Favoritos".equals(value))return "Minha lista";
        if("TV ao vivo".equals(value))return "Canais ao vivo";
        if("Todos".equals(value))return "Buscar";
        return value==null?"":value;
    }
    public static String count(int n,String singular,String plural){return Math.max(0,n)+" "+(n==1?singular:plural);}
    public static String seriesLabel(String title,int seasons,int episodes){return title+"\n"+seasons+" temp. · "+episodes+" ep.";}
}
