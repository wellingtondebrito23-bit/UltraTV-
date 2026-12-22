package br.com.ultratv.nativeapp;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.*;

/** Local M3U inspection, bounded memory and explicit selection. Never opens a stream URL. */
public final class LargePlaylistCore {
    private LargePlaylistCore(){}
    public static final int MAX_BYTES=200_000_000,MAX_LINES=3_000_000,MAX_RECORDS=1_000_000,MAX_LINE=32_768,MAX_BATCH=1000;
    private static final Pattern HEADER=Pattern.compile("(?i)#EXTM3U(?:\\s.*)?");
    private static final Pattern GROUP=attr("group-title"),NAME=attr("tvg-name"),ID=attr("tvg-id");
    private static Pattern attr(String key){return Pattern.compile("(?:^|\\s)"+Pattern.quote(key)+"\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')",Pattern.CASE_INSENSITIVE);}
    private static String value(Pattern p,String line){Matcher m=p.matcher(line);return m.find()?(m.group(1)!=null?m.group(1):m.group(2)):"";}
    private static String display(String line){boolean quoted=false;char quote=0;for(int i=0;i<line.length();i++){char c=line.charAt(i);if(quoted&&c==quote)quoted=false;else if(!quoted&&(c=='"'||c=='\'')){quoted=true;quote=c;}else if(!quoted&&c==',')return line.substring(i+1).trim();}return "";}
    public static final class Result {
        public final List<LibraryCore.Entry> rows;
        public final int total,https,http,invalid,matched,duplicates,omitted;
        Result(List<LibraryCore.Entry> rows,int total,int https,int http,int invalid,int matched,int duplicates,int omitted){
            this.rows=Collections.unmodifiableList(rows);this.total=total;this.https=https;this.http=http;this.invalid=invalid;this.matched=matched;this.duplicates=duplicates;this.omitted=omitted;
        }
    }
    /** Reads bounded UTF-8 lines from chunks, without allocating the whole file or unbounded lines. */
    private static final class Lines {
        final InputStream in;final MessageDigest digest;final byte[] buf=new byte[65536],line=new byte[MAX_LINE];int at=0,end=0,bytes=0,lines=0;
        Lines(InputStream in) throws IOException{this.in=in;try{digest=MessageDigest.getInstance("SHA-256");}catch(java.security.NoSuchAlgorithmException e){throw new IOException("SHA-256 indisponível",e);}}
        String next() throws IOException {
            int n=0;
            while(true){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Leitura cancelada.");
                if(at==end){int read=in.read(buf);if(read<0){if(n==0)return null;break;}if(read==0)continue;digest.update(buf,0,read);bytes+=read;if(bytes>MAX_BYTES)throw new IOException("Lista acima de 200 MB.");at=0;end=read;}
                int start=at;while(at<end&&buf[at]!='\n')at++;
                int size=at-start;if(n+size>MAX_LINE)throw new IOException("Linha acima de 32 KiB.");
                System.arraycopy(buf,start,line,n,size);n+=size;
                if(at<end){at++;break;}
            }
            if(++lines>MAX_LINES)throw new IOException("Limite de linhas excedido.");
            String s=new String(line,0,n,StandardCharsets.UTF_8);
            if(s.indexOf('\uFFFD')>=0||s.indexOf('\u0000')>=0)throw new IOException("Texto UTF-8 inválido.");
            return s.trim();
        }
    }
    public static Result scan(InputStream in,String category,String query,boolean allowHttp,int limit,Collection<LibraryCore.Entry> existing) throws IOException {
        if(in==null)throw new IOException("Arquivo indisponível.");
        String chosen=category==null?"Todos":category, normalized=LibraryCore.normalize(query);
        if("Todos".equals(chosen)&&normalized.isEmpty())throw new IOException("Escolha categoria ou palavra para filtrar.");
        if(limit<1||limit>MAX_BATCH)throw new IOException("Limite do lote inválido.");
        String[] terms=normalized.split("\\s+");Set<String> known=new HashSet<>();
        for(LibraryCore.Entry e:existing){String u=LibraryCore.source(e.url,null);if(u!=null)known.add(u);}
        List<LibraryCore.Entry> rows=new ArrayList<>(limit);
        Lines lines=new Lines(in);String s;
        do{s=lines.next();if(s!=null&&s.startsWith("\uFEFF"))s=s.substring(1).trim();}while(s!=null&&s.isEmpty());
        if(s==null||!HEADER.matcher(s).matches())throw new IOException("Lista M3U inválida.");
        String label="",group="",id="",tvg="",batch="";
        int total=0,http=0,https=0,invalid=0,matched=0,duplicates=0,omitted=0;
        while((s=lines.next())!=null){
            if(s.isEmpty())continue;
            if(LibraryCore.hlsDirective(s))throw new IOException("Manifesto HLS: cadastre a URL HTTPS diretamente.");
            if(s.startsWith("#EXTINF:")){label=display(s);group=value(GROUP,s);id=value(ID,s);tvg=value(NAME,s);continue;}
            if(s.startsWith("#EXTGRP:")){group=s.substring(8).trim();continue;}
            if(s.startsWith("#"))continue;
            if(++total>MAX_RECORDS)throw new IOException("Lista acima de um milhão de registros.");
            String u=LibraryCore.source(s,null);boolean clear=u!=null&&LibraryCore.cleartext(u);
            if(u==null)invalid++;
            else if(clear)http++;else https++;
            if(u!=null&&(!clear||allowHttp)){
                String name=label.isEmpty()?(tvg.isEmpty()?"Transmissão "+total:tvg):label;
                String cat=LibraryCore.category(group,name);if(cat.equals("A revisar")&&!id.trim().isEmpty())cat="TV ao vivo";
                String all=LibraryCore.normalize(name+" "+group+" "+cat);
                boolean matches=chosen.equals("Todos")||chosen.equals(cat);
                for(String term:terms)if(!all.contains(term)){matches=false;break;}
                if(matches){matched++;
                    if(known.contains(u))duplicates++;
                    else if(rows.size()>=limit)omitted++;
                    else{known.add(u);rows.add(new LibraryCore.Entry(LibraryCore.truncate(name,200),u,LibraryCore.truncate(group,120),cat,LibraryCore.format(u),batch,id));}
                }
            }
            label="";group="";id="";tvg="";
        }
        StringBuilder hash=new StringBuilder("m3u-sha256-");for(byte b:lines.digest.digest()){hash.append(Character.forDigit((b>>>4)&15,16));hash.append(Character.forDigit(b&15,16));}
        String origin=hash.toString();List<LibraryCore.Entry> sealed=new ArrayList<>(rows.size());
        for(LibraryCore.Entry e:rows)sealed.add(new LibraryCore.Entry(e.name,e.url,e.group,e.category,e.format,origin,e.tvgId));
        return new Result(sealed,total,https,http,invalid,matched,duplicates,omitted);
    }
}
