import org.aeronavis.storage.transfer.ArchiveSource;
import org.aeronavis.storage.transfer.RegionTransfer;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.util.HexFormat;
import java.util.Set;

import static java.nio.charset.StandardCharsets.UTF_8;

/** One disposable JVM per transfer attempt. Test keys are never packaged in Android. */
public final class TransferProbe {
    private static boolean verify(Set<String> allowed, String id, byte[] manifest, String signature) {
        if (!allowed.contains(id)) return false;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(("fixture-" + id).getBytes(UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(manifest)).equals(signature);
        } catch (GeneralSecurityException e) {
            throw new AssertionError(e);
        }
    }

    private static void trustTestOrigin() throws Exception {
        KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
        store.load(null, null);
        try (var in = Files.newInputStream(Path.of("origin.crt"))) {
            store.setCertificateEntry("loopback", CertificateFactory.getInstance("X.509")
                    .generateCertificate(in));
        }
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(store);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, factory.getTrustManagers(), null);
        HttpsURLConnection.setDefaultSSLSocketFactory(context.getSocketFactory());
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        String version = args[1];
        long length = Long.parseLong(args[2]);
        long floor = Long.parseLong(args[3]);
        Set<String> keys = Set.of(args[4].split(","));
        int port = Integer.parseInt(args[5]);
        String path = args[6];
        ArchiveSource source;
        if (port == 0) {
            source = ArchiveSource.local(() -> Files.newInputStream(Path.of(path)));
        } else {
            trustTestOrigin();
            source = ArchiveSource.https(URI.create("https://127.0.0.1:" + port + path).toURL());
        }
        var request = new RegionTransfer.Request("in-del-pragati-v1", version, length, 552, floor);
        var worker = new RegionTransfer(root, (id, raw, sig) -> verify(keys, id, raw, sig));
        try {
            var staged = worker.stage(request, source, () -> false, progress -> {});
            System.out.println("STAGED " + staged.releaseSequence());
        } catch (RegionTransfer.Failure e) {
            System.out.println(e.code);
        }
    }
}
