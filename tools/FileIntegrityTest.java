package com.often591.modify;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public final class FileIntegrityTest {
    private static int checks;
    private static void check(boolean ok, String message) { checks++; if (!ok) throw new AssertionError(message); }
    private static FileIntegrity.Result hash(byte[] data) throws IOException {
        return FileIntegrity.read(new ByteArrayInputStream(data), () -> false, n -> {});
    }
    private static String reference(byte[] data, String algorithm) throws Exception {
        StringBuilder out = new StringBuilder();
        for (byte n : MessageDigest.getInstance(algorithm).digest(data)) out.append(String.format("%02x", n & 255));
        return out.toString();
    }
    public static void main(String[] args) throws Exception {
        FileIntegrity.Result abc = hash("abc".getBytes(StandardCharsets.UTF_8));
        check(abc.bytes == 3, "Byte count");
        check(abc.sha256.equals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"), "SHA-256 known vector");
        check(abc.sha512.equals("ddaf35a193617abacc417349ae20413112e6fa4e89a97ea20a9eeee64b55d39a2192992a274fc1a836ba3c23a3feebbd454d4423643ce80e2a9ac94fa54ca49f"), "SHA-512 known vector");
        FileIntegrity.Result empty = hash(new byte[0]);
        check(empty.bytes == 0, "Empty count");
        check(empty.sha256.equals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"), "Empty hash");
        check(FileIntegrity.matches(abc, "  " + abc.sha256.toUpperCase(java.util.Locale.ROOT) + "\n"), "Trim uppercase");
        check(FileIntegrity.matches(abc, abc.sha512), "Compare SHA-512");
        check(!FileIntegrity.matches(abc, empty.sha256), "Mismatch");
        check(!FileIntegrity.matches(null, abc.sha256), "No result is never verified");
        check(FileIntegrity.expected(null) == null && FileIntegrity.expected("") == null, "Empty expected invalid");
        check(FileIntegrity.expected(abc.sha256 + " file.apk") == null, "No ambiguous filename suffix");
        check(FileIntegrity.checksumLine(abc.sha256+"  Modify.apk")[0].equals(abc.sha256),"sha256sum text");
        check(FileIntegrity.checksumLine(abc.sha512+" *a b.apk")[1].equals("a b.apk"),"sha512sum binary");
        check(FileIntegrity.checksumLine(abc.sha256+"  file\nextra")==null,"no ambiguous list");
        check(FileIntegrity.checksumLine(abc.sha256+"  file\u202eabc")==null,"no directional marks");
        check(FileIntegrity.expected(abc.sha256.substring(0, 63) + "\uFF21") == null, "Reject Unicode lookalike");
        check(abc.sameContent(hash(new byte[]{97, 98, 99})), "Same file");
        check(!abc.sameContent(hash(new byte[]{97, 98, 100})), "Different file same size");
        check(!abc.sameContent(null), "Absent comparison");
        byte[] data = new byte[5 * 1024 * 1024 + 17];
        new java.util.Random(19).nextBytes(data);
        AtomicLong last = new AtomicLong();
        FileIntegrity.Result large = FileIntegrity.read(new ByteArrayInputStream(data), () -> false, n -> {
            check(n > last.getAndSet(n), "Monotonic progress");
        });
        check(last.get() == data.length && large.bytes == data.length, "All bytes read");
        check(large.sha256.equals(reference(data, "SHA-256")), "Large SHA-256");
        check(large.sha512.equals(reference(data, "SHA-512")), "Large SHA-512");
        InputStream shortRead = new ByteArrayInputStream(new byte[]{1, 2, 3}) {
            boolean first = true;
            @Override public int read(byte[] b, int off, int len) { if (first) { first = false; return 0; } return super.read(b, off, Math.min(len, 1)); }
        };
        check(FileIntegrity.read(shortRead, () -> false, n -> {}).sameContent(hash(new byte[]{1,2,3})), "Zero/short read");
        AtomicBoolean cancelled = new AtomicBoolean();
        try { FileIntegrity.read(new ByteArrayInputStream(data), cancelled::get, n -> cancelled.set(true)); throw new AssertionError("Partial digest escaped cancellation"); }
        catch (InterruptedIOException expected) { checks++; }
        try { FileIntegrity.read(new ByteArrayInputStream(new byte[0]), () -> true, n -> {}); throw new AssertionError("Cancelled empty input"); }
        catch (InterruptedIOException expected) { checks++; }
        try { FileIntegrity.read(new InputStream() { public int read() throws IOException { throw new IOException("read failed"); } }, () -> false, n -> {}); throw new AssertionError("Partial digest escaped read failure"); }
        catch (IOException expected) { checks++; }
        System.out.println("FileIntegrityTest: " + checks + " assertions passed");
    }
}
