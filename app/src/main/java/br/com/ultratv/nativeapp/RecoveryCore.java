package br.com.ultratv.nativeapp;

/** Bounded retry policy for the selected source only. Never changes credentials or source. */
public final class RecoveryCore {
    public enum Issue {
        NONE("",false), NETWORK("Instabilidade de conexão.",true),
        OFFLINE("Sem internet. Aguardando conexão.",true),
        LIVE_WINDOW("Janela ao vivo expirou. Reconectando ao ponto atual.",true),
        SERVER("Servidor temporariamente indisponível.",true),
        AUTH("Acesso negado pela fonte. Confira sua autorização.",false),
        MISSING("Fonte indisponível ou removida.",false),
        RATE_LIMIT("Limite de acesso da fonte. Aguarde antes de tentar novamente.",false),
        CERTIFICATE("Certificado HTTPS inválido ou não confiável. Conexão protegida.",false),
        FORMAT("Formato, decodificador ou proteção não suportados.",false),
        UNKNOWN("Falha na reprodução. Consulte o diagnóstico ou escolha outra fonte.",false);
        public final String label; public final boolean retry;
        Issue(String label,boolean retry){this.label=label;this.retry=retry;}
    }
    public static final int MAX_ATTEMPTS=3;
    public static final long STALL_MS=15000,HEALTHY_MS=30000;
    private RecoveryCore(){}
    public static Issue classify(boolean invalidTls, int httpStatus, boolean transientNetwork, boolean liveWindow, boolean unsupported){
        if(invalidTls)return Issue.CERTIFICATE;
        if(httpStatus==401||httpStatus==403||httpStatus==407)return Issue.AUTH;
        if(httpStatus==404||httpStatus==410)return Issue.MISSING;
        if(httpStatus==429)return Issue.RATE_LIMIT;
        if(httpStatus==408||httpStatus==500||httpStatus==502||httpStatus==503||httpStatus==504)return Issue.SERVER;
        if(httpStatus>0)return Issue.UNKNOWN;
        if(unsupported)return Issue.FORMAT;
        if(liveWindow)return Issue.LIVE_WINDOW;
        if(transientNetwork)return Issue.NETWORK;
        return Issue.UNKNOWN;
    }
    public static long delay(int attempts){return attempts<0||attempts>=MAX_ATTEMPTS?-1:new long[]{2000,5000,10000}[attempts];}
    public static long resume(long position,long duration,boolean live,boolean ended){
        if(live||ended||position<0||duration>0&&position>=Math.max(0,duration-500))return 0;
        return position;
    }
    public static final class Watch {
        private long lastPosition, lastProgress, healthySince=-1;
        public Watch(long now,long position){reset(now,position);}
        public void reset(long now,long position){lastPosition=position;lastProgress=now;healthySince=-1;}
        /** Called periodically with a monotonic clock. A pause or suppression cannot count as a stall. */
        public boolean observe(long now,long position,boolean requested,boolean eligible,boolean moving){
            if(now<lastProgress||!requested||!eligible){reset(now,position);return false;}
            if(moving&&Math.abs(position-lastPosition)>100){
                if(healthySince<0)healthySince=now;
                lastPosition=position;lastProgress=now;return false;
            }
            healthySince=-1;lastPosition=position;
            return now-lastProgress>=STALL_MS;
        }
        public boolean recovered(long now){return healthySince>=0&&now>=healthySince&&now-healthySince>=HEALTHY_MS;}
    }
}
