package br.com.ultratv.nativeapp;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.*;

/** Downsamples local files and re-encodes them to remove original image metadata. */
final class PosterDecoder {
    static final int MAX_INPUT=8_000_000,MAX_DIM=4096,MAX_PIXELS=16_000_000,MAX_EDGE=640;
    private PosterDecoder(){}
    static byte[] normalize(InputStream in)throws IOException{
        if(in==null)throw new IOException("Imagem indisponível.");
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        byte[] chunk=new byte[8192];int n,total=0;
        while((n=in.read(chunk))!=-1){if(n==0)throw new IOException("Leitura interrompida.");total+=n;if(total>MAX_INPUT)throw new IOException("Imagem acima de 8 MB.");buffer.write(chunk,0,n);}
        byte[] raw=buffer.toByteArray();
        BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(raw,0,raw.length,opts);
        int w=opts.outWidth,h=opts.outHeight;if(w<1||h<1||w>MAX_DIM||h>MAX_DIM||(long)w*h>MAX_PIXELS)throw new IOException("Dimensões inválidas ou excessivas.");
        opts.inJustDecodeBounds=false;opts.inSampleSize=1;opts.inPreferredConfig=Bitmap.Config.RGB_565;
        while(Math.max(w,h)/opts.inSampleSize>2*MAX_EDGE)opts.inSampleSize*=2;
        Bitmap b=BitmapFactory.decodeByteArray(raw,0,raw.length,opts);
        if(b==null)throw new IOException("Formato de imagem inválido.");
        Bitmap scaled=b;
        try{
            int edge=Math.max(b.getWidth(),b.getHeight());
            if(edge>MAX_EDGE)scaled=Bitmap.createScaledBitmap(b,Math.max(1,b.getWidth()*MAX_EDGE/edge),Math.max(1,b.getHeight()*MAX_EDGE/edge),true);
            for(int quality:new int[]{84,72,58,42}){
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                if(scaled.compress(Bitmap.CompressFormat.JPEG,quality,out)&&out.size()<=ArtworkCore.MAX_POSTER)return out.toByteArray();
            }
            throw new IOException("Capa não pôde ser compactada.");
        }finally{if(scaled!=b)scaled.recycle();b.recycle();}
    }
    static Bitmap preview(ArtworkCore.Record r){return preview(r,MAX_EDGE);}
    static Bitmap preview(ArtworkCore.Record r,int maxEdge){
        if(!r.hasPoster())return null;byte[] data=r.poster();BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(data,0,data.length,opts);if(opts.outWidth<1||opts.outHeight<1||opts.outWidth>MAX_EDGE||opts.outHeight>MAX_EDGE)return null;
        opts.inJustDecodeBounds=false;opts.inPreferredConfig=Bitmap.Config.RGB_565;opts.inSampleSize=1;while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>maxEdge*2)opts.inSampleSize*=2;return BitmapFactory.decodeByteArray(data,0,data.length,opts);
    }
}
