package br.com.ultratv.nativeapp;

import java.io.*;
import java.security.*;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Local profiles. Restricted profiles are positive allowlists, not guessed age ratings. */
public final class ProfileCore {
    private ProfileCore(){}
    public static final String OWNER="owner";
    public static final int MAX_PROFILES=8;
    private static final int ITERATIONS=600000;
    public static final class Profile {
        public final String id,name;public final boolean restricted;
        Profile(String id,String name,boolean restricted){this.id=id;this.name=name;this.restricted=restricted;}
    }
    public static final class State {
        public final List<Profile> profiles;public final String active;
        private final byte[] salt,hash;
        public final int failures;public final long blockedUntil;
        State(List<Profile> profiles,String active,byte[] salt,byte[] hash,int failures,long blockedUntil){
            this.profiles=Collections.unmodifiableList(new ArrayList<>(profiles));this.active=active;this.salt=salt.clone();this.hash=hash.clone();this.failures=failures;this.blockedUntil=blockedUntil;
        }
        public Profile current(){return find(active);}
        public Profile find(String id){for(Profile p:profiles)if(p.id.equals(id))return p;return null;}
        public boolean hasPin(){return salt.length==16&&hash.length==32;}
        public boolean isOwner(){return OWNER.equals(active);}
        public boolean restricted(){Profile p=current();return p==null||p.restricted;}
    }
    public static State initial(){return new State(Collections.singletonList(new Profile(OWNER,"Principal",false)),OWNER,new byte[0],new byte[0],0,0);}
    public static boolean validPin(char[] pin){
        if(pin==null||pin.length<6||pin.length>12)return false;boolean same=true,ascending=true,descending=true;
        for(int i=0;i<pin.length;i++){
            if(pin[i]<'0'||pin[i]>'9')return false;
            if(i>0){same&=pin[i]==pin[0];ascending&=pin[i]==('0'+(pin[i-1]-'0'+1)%10);descending&=pin[i]==('0'+(pin[i-1]-'0'+9)%10);}
        }
        return !same&&!ascending&&!descending;
    }
    private static byte[] derive(char[] pin,byte[] salt)throws GeneralSecurityException{
        PBEKeySpec spec=new PBEKeySpec(pin,salt,ITERATIONS,256);
        try{return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();}
        finally{spec.clearPassword();}
    }
    public static State setPin(State state,char[] pin,boolean verified)throws GeneralSecurityException{
        if(!state.isOwner()||state.hasPin()&&!verified)throw new SecurityException("Responsável não autenticado.");
        if(!validPin(pin))throw new IllegalArgumentException("PIN deve ter 6 a 12 dígitos e não ser previsível.");
        byte[] salt=new byte[16];new SecureRandom().nextBytes(salt);byte[] hash=derive(pin,salt);
        try{return new State(state.profiles,state.active,salt,hash,0,0);}finally{Arrays.fill(hash,(byte)0);}
    }
    public static final class Auth {
        public final State state;public final boolean allowed;public final long remainingMillis;
        Auth(State state,boolean allowed,long remainingMillis){this.state=state;this.allowed=allowed;this.remainingMillis=remainingMillis;}
    }
    public static Auth authenticate(State state,char[] pin,long now)throws GeneralSecurityException{
        if(!state.hasPin())return new Auth(state,false,0);
        if(now<state.blockedUntil)return new Auth(state,false,Math.max(0,state.blockedUntil-now));
        boolean allowed=false;
        if(pin!=null&&pin.length>=6&&pin.length<=12){
            byte[] digest=derive(pin,state.salt);try{allowed=MessageDigest.isEqual(state.hash,digest);}finally{Arrays.fill(digest,(byte)0);}
        }
        if(allowed)return new Auth(new State(state.profiles,state.active,state.salt,state.hash,0,0),true,0);
        int failures=Math.min(64,state.failures+1);
        long delay=failures<3?0:30000L*(1L<<Math.min(6,failures-3));
        long until=delay==0?0:Math.min(Long.MAX_VALUE-delay,Math.max(0,now))+delay;
        return new Auth(new State(state.profiles,state.active,state.salt,state.hash,failures,until),false,delay);
    }
    public static State add(State state,String name,boolean restricted,boolean verified){
        if(!state.isOwner()||state.hasPin()&&!verified)throw new SecurityException("Responsável não autenticado.");
        if(restricted&&!state.hasPin())throw new SecurityException("Defina um PIN antes do perfil restrito.");
        if(state.profiles.size()>=MAX_PROFILES)throw new IllegalArgumentException("Limite de perfis.");
        String clean=name==null?"":name.trim();
        if(clean.isEmpty()||clean.length()>32)throw new IllegalArgumentException("Nome inválido.");
        for(Profile p:state.profiles)if(LibraryCore.normalize(p.name).equals(LibraryCore.normalize(clean)))throw new IllegalArgumentException("Nome de perfil já existe.");
        ArrayList<Profile> list=new ArrayList<>(state.profiles);list.add(new Profile(UUID.randomUUID().toString().replace("-",""),clean,restricted));
        return new State(list,state.active,state.salt,state.hash,state.failures,state.blockedUntil);
    }
    public static State activate(State state,String target,boolean verified){
        if(state.find(target)==null)throw new IllegalArgumentException("Perfil desconhecido.");
        if(state.restricted()&&!state.active.equals(target)&&!verified)throw new SecurityException("PIN necessário para sair do perfil restrito.");
        return new State(state.profiles,target,state.salt,state.hash,state.failures,state.blockedUntil);
    }
    public static boolean mayManageSources(State state){return state!=null&&!state.restricted();}
    public static List<LibraryCore.Entry> approvedSources(List<LibraryCore.Entry> owner,List<LibraryCore.Entry> existing,Set<String> chosen){
        Map<String,LibraryCore.Entry> prior=new HashMap<>();for(LibraryCore.Entry e:existing)prior.put(e.url,e);
        ArrayList<LibraryCore.Entry> result=new ArrayList<>();Set<String> seen=new HashSet<>();
        for(LibraryCore.Entry e:owner){
            if(!chosen.contains(e.url)||!LibraryCore.permitted(e.url,false)||!seen.add(e.url))continue;
            LibraryCore.Entry copy=new LibraryCore.Entry(e.name,e.url,e.group,e.category,e.format,e.batch,e.tvgId);
            LibraryCore.Entry old=prior.get(e.url);if(old!=null){copy.favorite=old.favorite;copy.position=old.position;copy.lastPlayed=old.lastPlayed;}
            result.add(copy);
        }
        return result;
    }
    public static byte[] encode(State state)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();try(DataOutputStream out=new DataOutputStream(bytes)){
            out.writeInt(1);out.writeUTF(state.active);out.writeInt(state.profiles.size());
            for(Profile p:state.profiles){out.writeUTF(p.id);out.writeUTF(p.name);out.writeBoolean(p.restricted);}
            out.writeInt(state.salt.length);out.write(state.salt);out.writeInt(state.hash.length);out.write(state.hash);out.writeInt(state.failures);out.writeLong(state.blockedUntil);
        }
        return bytes.toByteArray();
    }
    public static State decode(byte[] bytes)throws IOException{
        if(bytes==null||bytes.length>16000)throw new IOException("Metadados de perfil inválidos.");
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(bytes))){
            if(in.readInt()!=1)throw new IOException("Versão de perfis desconhecida.");String active=in.readUTF();int n=in.readInt();
            if(n<1||n>MAX_PROFILES)throw new IOException("Quantidade inválida.");
            ArrayList<Profile> profiles=new ArrayList<>();Set<String> ids=new HashSet<>(),names=new HashSet<>();boolean hasRestricted=false;
            for(int k=0;k<n;k++){
                String id=in.readUTF(),name=in.readUTF();boolean restricted=in.readBoolean();
                if(k==0?(!id.equals(OWNER)||restricted):!id.matches("[a-f0-9]{32}"))throw new IOException("Identidade inválida.");
                if(name.trim().isEmpty()||name.length()>32||!ids.add(id)||!names.add(LibraryCore.normalize(name)))throw new IOException("Perfil inválido.");
                hasRestricted|=restricted;profiles.add(new Profile(id,name,restricted));
            }
            if(!ids.contains(active))throw new IOException("Perfil ativo inválido.");
            int s=in.readInt();if(s!=0&&s!=16)throw new IOException("PIN inválido.");byte[] salt=new byte[s];in.readFully(salt);
            int h=in.readInt();if(h!=(s==0?0:32)||hasRestricted&&h==0)throw new IOException("PIN ausente.");byte[] hash=new byte[h];in.readFully(hash);
            int failures=in.readInt();long blockedUntil=in.readLong();
            if(failures<0||failures>64||blockedUntil<0||in.read()!=-1)throw new IOException("Estado de PIN inválido.");
            return new State(profiles,active,salt,hash,failures,blockedUntil);
        }
    }
}
