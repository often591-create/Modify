package com.often591.modify;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Synthetic APK Signing Blocks exercise scheme selection (v2/v3/v3.1 by API level),
 * rotation lineage and fail-closed parsing. Certificates are opaque bytes here
 * because the reader only fingerprints DER; Android performs real verification.
 * An optional argument is a real signed APK whose certificate must equal the
 * repository's permanent signing certificate.
 */
public final class ApkFactsTest {
    static final String FIXED = "6915564d906ef4e4e0391acf724655245c8ef5549dcd5599e15cdcf5d8107428";
    static final byte[] A = "certificate-A".getBytes(StandardCharsets.UTF_8), B = "certificate-B".getBytes(StandardCharsets.UTF_8),
            C = "certificate-C".getBytes(StandardCharsets.UTF_8);

    static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }

    static final class Out {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Out u32(int v) { ByteBuffer b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN); b.putInt(v); write(b.array()); return this; }
        Out u64(long v) { ByteBuffer b = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN); b.putLong(v); write(b.array()); return this; }
        Out write(byte[] v) { bytes.write(v, 0, v.length); return this; }
        Out prefixed(byte[] v) { return u32(v.length).write(v); }
        byte[] done() { return bytes.toByteArray(); }
    }
    static byte[] seq(byte[]... items) { Out o = new Out(); for (byte[] i : items) o.prefixed(i); return o.done(); }

    static byte[] v2Signer(byte[] cert) {
        byte[] signed = new Out().prefixed(new byte[0]).prefixed(seq(cert)).prefixed(new byte[0]).done();
        return new Out().prefixed(signed).prefixed(new byte[0]).prefixed(new byte[]{1}).done();
    }
    static byte[] lineage(byte[][] certs, int[] flags) {
        Out o = new Out().u32(1);
        for (int i = 0; i < certs.length; i++) {
            byte[] signed = new Out().prefixed(certs[i]).u32(0x0103).done();
            o.prefixed(new Out().prefixed(signed).u32(flags[i]).u32(0x0103).prefixed(new byte[]{9}).done());
        }
        return o.done();
    }
    static byte[] v3Signer(byte[] cert, int min, int max, byte[] lineage) {
        byte[] attributes = lineage == null ? new byte[0]
                : seq(new Out().u32(ApkFacts.PROOF_OF_ROTATION).write(lineage).done());
        byte[] signed = new Out().prefixed(new byte[0]).prefixed(seq(cert)).u32(min).u32(max).prefixed(attributes).done();
        return new Out().prefixed(signed).u32(min).u32(max).prefixed(new byte[0]).prefixed(new byte[]{1}).done();
    }
    static byte[] scheme(byte[]... signers) { return new Out().prefixed(seq(signers)).done(); }

    /** A zip with optional native libraries and an APK Signing Block inserted before its central directory. */
    static File apk(File dir, String name, int[] ids, byte[][] values, boolean corruptSize) throws Exception {
        ByteArrayOutputStream zipBytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(zipBytes)) {
            zip.putNextEntry(new ZipEntry("AndroidManifest.xml")); zip.write(new byte[16]); zip.closeEntry();
            zip.putNextEntry(new ZipEntry("lib/arm64-v8a/liba.so")); zip.write(new byte[1000]); zip.closeEntry();
            zip.putNextEntry(new ZipEntry("lib/arm64-v8a/libb.so")); zip.write(new byte[24]); zip.closeEntry();
            zip.putNextEntry(new ZipEntry("lib/x86_64/liba.so")); zip.write(new byte[500]); zip.closeEntry();
            zip.putNextEntry(new ZipEntry("lib/nested/dir/libc.so")); zip.write(new byte[7]); zip.closeEntry();
        }
        byte[] data = zipBytes.toByteArray();
        if (ids.length > 0) {
            Out pairs = new Out();
            for (int i = 0; i < ids.length; i++) pairs.u64(values[i].length + 4).u32(ids[i]).write(values[i]);
            byte[] body = pairs.done();
            long size = body.length + 8 + 16;
            byte[] block = new Out().u64(size).write(body).u64(corruptSize ? size + 1 : size)
                    .write("APK Sig Block 42".getBytes(StandardCharsets.US_ASCII)).done();
            ByteBuffer d = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
            int eocd = data.length - 22;
            check(d.getInt(eocd) == 0x06054b50, "test zip has a comment");
            int cd = d.getInt(eocd + 16);
            byte[] out = new byte[data.length + block.length];
            System.arraycopy(data, 0, out, 0, cd);
            System.arraycopy(block, 0, out, cd, block.length);
            System.arraycopy(data, cd, out, cd + block.length, data.length - cd);
            ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN).putInt(out.length - 22 + 16, cd + block.length);
            data = out;
        }
        File file = new File(dir, name);
        try (FileOutputStream o = new FileOutputStream(file)) { o.write(data); }
        return file;
    }

    /** A JDK-signed v1-only jar: the PKCS#7 signer certificate must match the keystore certificate. */
    static void v1(File dir) throws Exception {
        String home = System.getProperty("java.home");
        String suffix=File.separatorChar=='\\'?".exe":"";
        File keytool = new File(home, "bin/keytool"+suffix), jarsigner = new File(home, "bin/jarsigner"+suffix);
        if (!keytool.canExecute() || !jarsigner.canExecute()) { System.out.println("v1 check skipped: JDK signing tools unavailable"); return; }
        File store = new File(dir, "v1.p12"), cert = new File(dir, "v1.der");
        File jar = apk(dir, "v1.apk", new int[0], new byte[0][], false);
        run(keytool.getPath(), "-genkeypair", "-keystore", store.getPath(), "-storetype", "PKCS12", "-storepass", "testpass",
                "-alias", "v1", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=Modify v1 test", "-validity", "2");
        run(keytool.getPath(), "-exportcert", "-keystore", store.getPath(), "-storepass", "testpass", "-alias", "v1", "-file", cert.getPath());
        run(jarsigner.getPath(), "-keystore", store.getPath(), "-storepass", "testpass", jar.getPath(), "v1");
        ApkFacts facts = ApkFacts.read(jar, 30);
        check(facts.signers.known() && facts.signers.scheme.equals("v1"), "v1 signer unreadable: " + facts.signers.unknown);
        check(facts.signers.current.equals(Arrays.asList(ApkFacts.sha256(Files.readAllBytes(cert.toPath())))), "v1 certificate mismatch");
    }
    static void run(String... command) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        byte[] output = ApkManifest.bounded(process.getInputStream(), 1 << 20);
        if (process.waitFor() != 0) throw new AssertionError(String.join(" ", command) + "\n" + new String(output, StandardCharsets.UTF_8));
    }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("apkfacts").toFile();
        String a = ApkFacts.sha256(A), b = ApkFacts.sha256(B), c = ApkFacts.sha256(C);

        File v2 = apk(dir, "v2.apk", new int[]{ApkFacts.V2_ID}, new byte[][]{scheme(v2Signer(A))}, false);
        ApkFacts facts = ApkFacts.read(v2, 26);
        check(facts.signers.known() && facts.signers.current.equals(Arrays.asList(a)) && facts.signers.scheme.equals("v2"), "v2 signer");
        check(facts.nativeBytes.get("arm64-v8a") == 1024 && facts.nativeBytes.get("x86_64") == 500, "native sizes " + facts.nativeBytes);
        check(!facts.nativeBytes.containsKey("nested"), "nested lib directories are not ABIs");

        byte[] line = lineage(new byte[][]{A, B}, new int[]{ApkFacts.CAPABILITY_INSTALLED_DATA | 0x1e, 0});
        File rotated = apk(dir, "v3.apk", new int[]{ApkFacts.V2_ID, ApkFacts.V3_ID},
                new byte[][]{scheme(v2Signer(A)), scheme(v3Signer(B, 28, Integer.MAX_VALUE, line))}, false);
        facts = ApkFacts.read(rotated, 27);
        check(facts.signers.current.equals(Arrays.asList(a)) && facts.signers.scheme.equals("v2"), "API 27 uses v2");
        facts = ApkFacts.read(rotated, 30);
        check(facts.signers.current.equals(Arrays.asList(b)) && facts.signers.scheme.equals("v3"), "API 30 uses v3");
        check(facts.signers.lineage.equals(Arrays.asList(a, b)), "lineage order " + facts.signers.lineage);
        check((facts.signers.lineageFlags.get(a) & ApkFacts.CAPABILITY_INSTALLED_DATA) != 0, "lineage flags kept");

        File targeted = apk(dir, "v31.apk", new int[]{ApkFacts.V2_ID, ApkFacts.V3_ID, ApkFacts.V31_ID},
                new byte[][]{scheme(v2Signer(A)), scheme(v3Signer(B, 28, Integer.MAX_VALUE, null)),
                        scheme(v3Signer(C, 33, Integer.MAX_VALUE, lineage(new byte[][]{B, C}, new int[]{1, 0})))}, false);
        check(ApkFacts.read(targeted, 34).signers.current.equals(Arrays.asList(c)), "API 34 uses v3.1");
        check(ApkFacts.read(targeted, 34).signers.scheme.equals("v3.1"), "v3.1 scheme named");
        check(ApkFacts.read(targeted, 31).signers.current.equals(Arrays.asList(b)), "API 31 ignores v3.1");

        File ranged = apk(dir, "ranged.apk", new int[]{ApkFacts.V3_ID},
                new byte[][]{scheme(v3Signer(B, 33, Integer.MAX_VALUE, null))}, false);
        check(!ApkFacts.read(ranged, 30).signers.known(), "v3-only without a signer for this SDK is unknown");

        File twoSigners = apk(dir, "two.apk", new int[]{ApkFacts.V2_ID}, new byte[][]{scheme(v2Signer(B), v2Signer(A))}, false);
        check(ApkFacts.read(twoSigners, 26).signers.current.equals(Arrays.asList(a, b).stream().sorted()
                .collect(java.util.stream.Collectors.toList())), "multiple signers sorted as a set");

        File corrupt = apk(dir, "corrupt.apk", new int[]{ApkFacts.V2_ID}, new byte[][]{scheme(v2Signer(A))}, true);
        check(!ApkFacts.read(corrupt, 30).signers.known(), "inconsistent block size fails closed");

        byte[] truncated = Arrays.copyOf(scheme(v2Signer(A)), 9);
        File broken = apk(dir, "broken.apk", new int[]{ApkFacts.V2_ID}, new byte[][]{truncated}, false);
        check(!ApkFacts.read(broken, 30).signers.known(), "truncated signer fails closed");

        File mismatch = apk(dir, "mismatch.apk", new int[]{ApkFacts.V3_ID},
                new byte[][]{scheme(v3Signer(C, 28, Integer.MAX_VALUE, line))}, false);
        check(!ApkFacts.read(mismatch, 30).signers.known(), "lineage that does not end at the signer fails closed");

        File duplicate = apk(dir, "dup.apk", new int[]{ApkFacts.V2_ID, ApkFacts.V2_ID},
                new byte[][]{scheme(v2Signer(A)), scheme(v2Signer(B))}, false);
        check(!ApkFacts.read(duplicate, 30).signers.known(), "duplicate scheme blocks fail closed");

        File unsigned = apk(dir, "unsigned.apk", new int[0], new byte[0][], false);
        check(!ApkFacts.read(unsigned, 30).signers.known(), "unsigned zip is unknown");

        v1(dir);
        if (args.length > 0 && new File(args[0]).isFile()) {
            for (int sdk : new int[]{26, 28, 35, 37}) {
                ApkFacts real = ApkFacts.read(new File(args[0]), sdk);
                check(real.signers.known(), "real APK signer unreadable at API " + sdk + ": " + real.signers.unknown);
                check(real.signers.current.equals(Arrays.asList(FIXED)), "real APK certificate at API " + sdk + ": " + real.signers.current);
            }
            ApkFacts real = ApkFacts.read(new File(args[0]), 35);
            for (String abi : new String[]{"arm64-v8a", "armeabi-v7a", "x86", "x86_64"})
                check(real.nativeBytes.containsKey(abi), "real APK missing native ABI " + abi + " " + real.nativeBytes);
            System.out.println("Real APK signer " + real.signers.scheme + " " + real.signers.current.get(0));
        }
        for (File f : dir.listFiles()) f.delete();
        dir.delete();
        System.out.println("APK facts tests passed");
    }
}
