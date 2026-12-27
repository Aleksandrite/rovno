import com.android.apksig.ApkSigner;
import com.android.apksig.ApkVerifier;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.zip.*;

public class SignRovno {
    private static byte[] read(ZipFile zip, String filename) throws IOException {
        var entries = zip.stream().filter(e -> {
            String name = e.getName().replace('\\', '/');
            return name.substring(name.lastIndexOf('/') + 1).equalsIgnoreCase(filename);
        }).toList();
        if (entries.size() != 1) throw new IOException("Expected one " + filename + " in your private archive");
        try (InputStream stream = zip.getInputStream(entries.get(0))) {
            byte[] data = stream.readNBytes(2_000_001);
            if (data.length > 2_000_000) throw new IOException("Unexpected file size");
            return data;
        }
    }

    public static void main(String[] args) throws Exception {
        Path input = Path.of("Rovno-2.1.9-unsigned.apk");
        Path output = Path.of("Rovno-2.1.9.apk");
        if (Files.exists(output)) throw new IOException("Move the existing Rovno-2.1.9.apk before signing again.");
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(input));
        if (!HexFormat.of().formatHex(digest).equals("RELEASE_SHA256"))
            throw new IOException("Unexpected APK checksum. Download the original kit again.");
        Path archive = Path.of(args.length > 0 ? args[0] : "Rovno-private-1.9.8.zip");
        if (!Files.isRegularFile(archive)) throw new IOException("Place Rovno-private-1.9.8.zip next to Sign-Rovno.cmd or drag the archive onto it.");
        PrivateKey key;
        X509Certificate cert;
        try (var zip = new ZipFile(archive.toFile())) {
            char[] password = new String(read(zip, "password.txt"), StandardCharsets.UTF_8)
                .replace("\uFEFF","").lines().findFirst().orElseThrow().toCharArray();
            try {
                var store = KeyStore.getInstance("PKCS12");
                store.load(new ByteArrayInputStream(read(zip,"rovno.p12")), password);
                key = (PrivateKey) store.getKey("rovno",password);
                cert = (X509Certificate) store.getCertificate("rovno");
                if (key == null || cert == null) throw new GeneralSecurityException("Missing alias rovno");
            } finally { Arrays.fill(password,'\0'); }
        }
        var config = new ApkSigner.SignerConfig.Builder("rovno",key,List.of(cert)).build();
        Path temp = Files.createTempFile(Path.of("."),"signing-", ".tmp");
        try {
            new ApkSigner.Builder(List.of(config)).setInputApk(input.toFile()).setOutputApk(temp.toFile())
                .setMinSdkVersion(26).setV1SigningEnabled(false).setV2SigningEnabled(true)
                .setV3SigningEnabled(true).setV4SigningEnabled(false).build().sign();
            var result = new ApkVerifier.Builder(temp.toFile()).build().verify();
            if (!result.isVerified() || !result.isVerifiedUsingV2Scheme() || !result.isVerifiedUsingV3Scheme()
                    || !result.getSignerCertificates().contains(cert))
                throw new GeneralSecurityException("APK verification failed: " + result.getErrors());
            Files.move(temp,output);
            System.out.println("OK: Rovno-2.1.9.apk signed and verified (v2 + v3).");
        } finally { Files.deleteIfExists(temp); }
    }
}
