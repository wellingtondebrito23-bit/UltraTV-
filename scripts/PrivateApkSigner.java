import com.android.apksig.ApkSigner;
import com.android.apksig.ApkVerifier;
import java.io.File;
import java.io.FileInputStream;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Arrays;
import java.util.List;

/** Local QA packaging only. No networking or password arguments. */
public final class PrivateApkSigner {
    public static void main(String[] args) throws Exception {
        if(args.length==2 && "verify".equals(args[0])){
            ApkVerifier.Result result=new ApkVerifier.Builder(new File(args[1])).build().verify();
            if(!result.isVerified()||!result.isVerifiedUsingV2Scheme())throw new IllegalStateException("APK signature verification failed");
            System.out.println("APK verified: v1="+result.isVerifiedUsingV1Scheme()+" v2="+result.isVerifiedUsingV2Scheme()+" v3="+result.isVerifiedUsingV3Scheme());
            return;
        }
        if(args.length!=4 || !"sign".equals(args[0]))throw new IllegalArgumentException("sign input.apk output.apk key.p12 | verify apk");
        File in=new File(args[1]),out=new File(args[2]),keyfile=new File(args[3]);
        if(!in.isFile()||out.exists()||!keyfile.isFile())throw new IllegalArgumentException("Invalid local input/output");
        String secret=System.getenv("ULTRACINE_QA_PASS");if(secret==null||secret.isEmpty())throw new IllegalStateException("Local password required");
        char[] pass=secret.toCharArray();
        try{
            KeyStore ks=KeyStore.getInstance("PKCS12");
            try(FileInputStream stream=new FileInputStream(keyfile)){ks.load(stream,pass);}
            PrivateKey key=(PrivateKey)ks.getKey("ultracine-qa",pass);
            List<X509Certificate> certs=new ArrayList<>();
            for(Certificate cert:ks.getCertificateChain("ultracine-qa"))certs.add((X509Certificate)cert);
            ApkSigner.SignerConfig config=new ApkSigner.SignerConfig.Builder("UltraCineQA",key,certs).build();
            new ApkSigner.Builder(Collections.singletonList(config)).setInputApk(in).setOutputApk(out)
                .setMinSdkVersion(23).setV1SigningEnabled(true).setV2SigningEnabled(true).setV3SigningEnabled(true).build().sign();
        }finally{Arrays.fill(pass,'\0');}
        main(new String[]{"verify",args[2]});
    }
}
