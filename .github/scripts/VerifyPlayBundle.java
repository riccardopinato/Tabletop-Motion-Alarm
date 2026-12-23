import java.io.OutputStream;
import java.security.CodeSigner;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;
import java.util.jar.JarFile;

// JAR signature validation for an AAB, not Play signing or Play acceptance.
class VerifyPlayBundle {
    public static void main(String[] args) throws Exception {
        if (args.length != 2 || !args[1].matches("[0-9A-F]{64}")) {
            throw new IllegalArgumentException("Expected bundle and uppercase SHA-256");
        }
        var digest = MessageDigest.getInstance("SHA-256");
        try (var jar = new JarFile(args[0], true)) {
            if (jar.getJarEntry("base/manifest/AndroidManifest.xml") == null ||
                jar.getJarEntry("BundleConfig.pb") == null) {
                throw new SecurityException("Not a base Android App Bundle");
            }
            int verified = 0;
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                if (entry.isDirectory()) continue;
                var name = entry.getName().toUpperCase(Locale.ROOT);
                if (name.matches("META-INF/(MANIFEST[.]MF|[^/]+[.](SF|RSA|DSA|EC)|SIG-[^/]+)")) continue;
                try (var stream = jar.getInputStream(entry)) {
                    // Must consume the verified stream before trusting getCodeSigners().
                    stream.transferTo(OutputStream.nullOutputStream());
                }
                CodeSigner[] signers = entry.getCodeSigners();
                if (signers == null || signers.length != 1) {
                    throw new SecurityException("Missing or unexpected signers: " + entry.getName());
                }
                var leaf = signers[0].getSignerCertPath().getCertificates().get(0);
                String actual = HexFormat.of().withUpperCase().formatHex(digest.digest(leaf.getEncoded()));
                if (!actual.equals(args[1])) throw new SecurityException("Upload certificate mismatch");
                verified++;
            }
            if (verified == 0) throw new SecurityException("No verified bundle entries");
            System.out.println("Verified AAB payload entries: " + verified);
        }
    }
}
