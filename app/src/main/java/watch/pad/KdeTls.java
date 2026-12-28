package watch.pad;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.math.BigInteger;
import java.net.Socket;
import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.net.ssl.*;
import javax.security.auth.x500.X500Principal;

import static java.nio.charset.StandardCharsets.US_ASCII;

/** KDE Connect uses self-signed certificates whose CN is the device ID. */
final class KdeTls extends X509ExtendedKeyManager {
    private static final String ALIAS = "watch.pad.kde";
    private final PrivateKey key;
    private final X509Certificate cert;
    final String id;

    static synchronized KdeTls load() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (!store.containsAlias(ALIAS)) {
            String id = UUID.randomUUID().toString().replace("-", "");
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA", "AndroidKeyStore");
            generator.initialize(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setKeySize(2048).setCertificateSubject(new X500Principal("CN=" + id))
                    .setCertificateNotBefore(new Date(0)).setCertificateNotAfter(new Date(4102444800000L))
                    .setDigests("SHA-256", "SHA-384", "SHA-512", "NONE")
                    .setSignaturePaddings("PKCS1", "PSS").build());
            generator.generateKeyPair();
        }
        return new KdeTls((PrivateKey) store.getKey(ALIAS, null), (X509Certificate) store.getCertificate(ALIAS));
    }

    private KdeTls(PrivateKey key, X509Certificate cert) {
        this.key = key;
        this.cert = cert;
        id = cert.getSubjectX500Principal().getName().substring(3);
    }

    public String[] getClientAliases(String type, Principal[] issuers) {
        return "RSA".equals(type) ? new String[]{ALIAS} : null;
    }
    public String chooseClientAlias(String[] types, Principal[] issuers, Socket socket) {
        for (String type : types) if ("RSA".equals(type)) return ALIAS;
        return null;
    }
    public String chooseEngineClientAlias(String[] types, Principal[] issuers, SSLEngine engine) {
        return chooseClientAlias(types, issuers, null);
    }
    public String[] getServerAliases(String type, Principal[] issuers) { return null; }
    public String chooseServerAlias(String type, Principal[] issuers, Socket socket) { return null; }
    public X509Certificate[] getCertificateChain(String alias) { return new X509Certificate[]{cert}; }
    public PrivateKey getPrivateKey(String alias) { return key; }

    static String pin(X509Certificate certificate) throws CertificateException {
        return Base64.encodeToString(certificate.getEncoded(), Base64.NO_WRAP);
    }

    SSLSocket connect(Socket tcp, String peerId, String trusted) throws Exception {
        X509TrustManager verifier = new X509TrustManager() {
            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            public void checkClientTrusted(X509Certificate[] chain, String type) throws CertificateException {
                throw new CertificateException();
            }
            public void checkServerTrusted(X509Certificate[] chain, String type) throws CertificateException {
                X509Certificate leaf = chain[0];
                String subject = leaf.getSubjectX500Principal().getName();
                if (!Pattern.compile("(?:^|,)CN=" + Pattern.quote(peerId) + "(?:,|$)").matcher(subject).find()
                        || (trusted != null && !trusted.equals(pin(leaf)))) throw new CertificateException();
            }
        };
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(new KeyManager[]{this}, new TrustManager[]{verifier}, null);
        SSLSocket tls = (SSLSocket) context.getSocketFactory().createSocket(tcp,
                tcp.getInetAddress().getHostAddress(), tcp.getPort(), true);
        tls.setUseClientMode(true);
        tls.setSoTimeout(6000);
        tls.startHandshake();
        return tls;
    }

    String verificationCode(X509Certificate peer, long timestamp) throws Exception {
        byte[] a = cert.getPublicKey().getEncoded(), b = peer.getPublicKey().getEncoded();
        int i = 0;
        while (i < Math.min(a.length, b.length) && a[i] == b[i]) ++i;
        boolean swap = i == Math.min(a.length, b.length) ? a.length < b.length : (a[i]&255) < (b[i]&255);
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        hash.update(swap ? b : a);
        hash.update(swap ? a : b);
        byte[] bytes = hash.digest(Long.toString(timestamp).getBytes(US_ASCII));
        return String.format(Locale.ROOT, "%064X", new BigInteger(1, bytes)).substring(0, 8);
    }
}
