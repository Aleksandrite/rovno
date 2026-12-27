import com.android.apksig.ApkSigner;
import com.android.apksig.ApkVerifier;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.X509Certificate;
import java.util.*;
import net.lingala.zip4j.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipEntry;

public class SignRovno {
    private static byte[] readBounded(InputStream stream) throws IOException {
        byte[] data = stream.readNBytes(2_000_001);
        if (data.length > 2_000_000) throw new IOException("Unexpected file size");
        return data;
    }

    private static char[] archivePassword(Path archive) throws IOException {
        String name = archive.getFileName().toString().replaceFirst("(?i)\\.zip$", "");
        Path file = archive.resolveSibling(name + "-password.txt");
        if (Files.isRegularFile(file) && Files.size(file) < 4096)
            return Files.readString(file).replace("\uFEFF","").stripTrailing().toCharArray();
        Console console = System.console();
        if (console != null) {
            char[] password = console.readPassword("Private ZIP password: ");
            if (password != null) return password;
        }
        throw new IOException("Place " + file.getFileName() + " beside your private ZIP.");
    }

    private static byte[] read(ZipFile zip, String filename) throws IOException {
        var entries = zip.getFileHeaders().stream().filter(e -> {
            String name = e.getFileName().replace('\\', '/');
            return name.substring(name.lastIndexOf('/') + 1).equalsIgnoreCase(filename);
        }).toList();
        if (entries.size() != 1) throw new IOException("Expected one " + filename + " in your archive");
        try (InputStream stream = zip.getInputStream(entries.get(0))) {
            return readBounded(stream);
        }
    }

    // Only the two required files are read. Nothing from either ZIP is extracted to disk.
    private static Map<String,byte[]> signingFiles(Path archive) throws IOException {
        char[] password = null;
        try (var zip = new ZipFile(archive.toFile())) {
            if (zip.isEncrypted()) {
                password = archivePassword(archive);
                zip.setPassword(password);
            }
            boolean nested = zip.getFileHeaders().stream().anyMatch(e ->
                e.getFileName().toLowerCase(Locale.ROOT).endsWith("rovno-private-signing.zip"));
            if (!nested) return Map.of("rovno.p12",read(zip,"rovno.p12"),"password.txt",read(zip,"password.txt"));
            var files = new HashMap<String,byte[]>();
            try (var inner = new ZipInputStream(new ByteArrayInputStream(read(zip,"Rovno-private-signing.zip")))) {
                int count = 0;
                for (ZipEntry e; (e=inner.getNextEntry())!=null;) {
                    if (++count > 32) throw new IOException("Unexpected nested ZIP contents");
                    byte[] data = readBounded(inner);
                    String name = e.getName();
                    if ((name.equals("rovno.p12") || name.equals("password.txt")) && files.put(name,data)!=null)
                        throw new IOException("Duplicate signing file");
                }
            }
            if (files.size()!=2) throw new IOException("Missing key or password in signing ZIP");
            return files;
        } finally {
            if (password!=null) Arrays.fill(password,'\0');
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
        try {
            var files = signingFiles(archive);
            char[] password = new String(files.get("password.txt"), StandardCharsets.UTF_8)
                .replace("\uFEFF","").lines().findFirst().orElseThrow().toCharArray();
            try {
                var store = KeyStore.getInstance("PKCS12");
                store.load(new ByteArrayInputStream(files.get("rovno.p12")), password);
                key = (PrivateKey) store.getKey("rovno",password);
                cert = (X509Certificate) store.getCertificate("rovno");
                if (key == null || cert == null) throw new GeneralSecurityException("Missing alias rovno");
            } finally { Arrays.fill(password,'\0'); }
        } catch (net.lingala.zip4j.exception.ZipException e) {
            throw new IOException("Cannot open the private ZIP. Check its password and the archive.", e);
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
