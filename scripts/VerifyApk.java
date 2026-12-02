import com.android.apksig.ApkVerifier;
import java.io.File;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.HexFormat;
import java.util.TreeSet;

// Read only certificates from cryptographically verified APK signer results.
// Never trust an unverified signing block or a Source Stamp as an app signer.
class VerifyApk {
    public static void main(String[] args) throws Exception {
        var result = new ApkVerifier.Builder(new File(args[0])).build().verify();
        if (!result.isVerified()) {
            throw new SecurityException("APK signature verification failed: " + result.getErrors());
        }
        var certs = new TreeSet<String>();
        for (var cert : result.getSignerCertificates()) add(certs, cert);
        if (result.isVerifiedUsingV1Scheme())
            for (var signer : result.getV1SchemeSigners()) add(certs, signer.getCertificate());
        if (result.isVerifiedUsingV2Scheme())
            for (var signer : result.getV2SchemeSigners()) add(certs, signer.getCertificate());
        if (result.isVerifiedUsingV3Scheme())
            for (var signer : result.getV3SchemeSigners()) add(certs, signer.getCertificate());
        if (result.isVerifiedUsingV31Scheme())
            for (var signer : result.getV31SchemeSigners()) add(certs, signer.getCertificate());
        if (certs.isEmpty()) throw new SecurityException("No verified APK signers");
        for (var fingerprint : certs) System.out.println(fingerprint);
    }

    private static void add(TreeSet<String> fingerprints, X509Certificate cert) throws Exception {
        if (cert == null) throw new SecurityException("Missing verified signer certificate");
        fingerprints.add(HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(cert.getEncoded())));
    }
}
