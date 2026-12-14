package com.often591.modify;

import java.io.*;
import java.math.BigInteger;
import java.net.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

public final class AdbClientTest {
    interface Behavior { void run(Fake f) throws Exception; }

    static final class Fake {
        final Socket s; final DataInputStream in; final OutputStream out;
        Fake(Socket s) throws IOException { this.s = s; in = new DataInputStream(new BufferedInputStream(s.getInputStream())); out = s.getOutputStream(); }
        AdbClient.Message read() throws IOException {
            byte[] h = new byte[24]; in.readFully(h);
            ByteBuffer b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
            int c = b.getInt(), a0 = b.getInt(), a1 = b.getInt(), len = b.getInt(); b.getInt(); int magic = b.getInt();
            if (magic != ~c) throw new IOException("bad magic from client");
            byte[] d = new byte[len]; in.readFully(d);
            return new AdbClient.Message(c, a0, a1, d);
        }
        void send(int c, int a0, int a1, byte[] d) throws IOException { out.write(AdbClient.encode(c, a0, a1, d)); out.flush(); }
    }

    static boolean verify(byte[] struct, byte[] token, byte[] sig) throws Exception {
        ByteBuffer b = ByteBuffer.wrap(struct).order(ByteOrder.LITTLE_ENDIAN);
        check(b.getInt() == 64, "word count");
        long n0inv = b.getInt() & 0xffffffffL;
        byte[] nle = new byte[256]; b.get(nle); byte[] rrle = new byte[256]; b.get(rrle);
        int e = b.getInt();
        BigInteger n = le(nle), rr = le(rrle);
        check(e == 65537, "exponent");
        // Montgomery constants: n0inv * n[0] == -1 (mod 2^32), rr == 2^4096 mod n.
        check(((n0inv * n.mod(BigInteger.ONE.shiftLeft(32)).longValue()) & 0xffffffffL) == 0xffffffffL, "n0inv");
        check(rr.equals(BigInteger.ONE.shiftLeft(4096).mod(n)), "rr");
        PublicKey pub = KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(n, BigInteger.valueOf(e)));
        byte[] prefix = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};
        byte[] block = new byte[35]; System.arraycopy(prefix, 0, block, 0, 15); System.arraycopy(token, 0, block, 15, 20);
        Signature v = Signature.getInstance("NONEwithRSA"); v.initVerify(pub); v.update(block);
        return v.verify(sig);
    }
    static BigInteger le(byte[] x) { byte[] be = new byte[x.length]; for (int i = 0; i < x.length; i++) be[i] = x[x.length - 1 - i]; return new BigInteger(1, be); }
    static byte[] structFromAuth(byte[] auth) {
        int end = auth.length; if (auth[end - 1] == 0) end--;
        String s = new String(auth, 0, end, StandardCharsets.US_ASCII);
        String b64 = s.substring(0, s.indexOf(' '));
        return Base64.getDecoder().decode(b64);
    }

    static AdbClient.Message run(AdbKey key, Behavior fake, Behavior client, AtomicReference<Throwable> err) throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread t = new Thread(() -> {
                try (Socket s = server.accept()) { fake.run(new Fake(s)); } catch (Throwable e) { err.set(e); }
            });
            t.start();
            client.run(null);
            t.join(15000);
            if (err.get() != null) throw new AssertionError("fake adbd: " + err.get(), err.get());
        }
        return null;
    }

    public static void main(String[] args) throws Exception {
        AdbKey key = AdbKey.generate();
        AdbKey again = AdbKey.fromPkcs8(key.pkcs8());
        check(key.fingerprint().equals(again.fingerprint()), "key persists");

        // 1) Unknown key: signature rejected -> public key offered -> accepted.
        AtomicReference<Throwable> err = new AtomicReference<>();
        final byte[] token = new byte[20]; new SecureRandom().nextBytes(token);
        int[] port = new int[1];
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread t = new Thread(() -> {
                try (Socket sock = server.accept()) {
                    Fake f = new Fake(sock);
                    AdbClient.Message cn = f.read(); check(cn.command == AdbClient.CNXN, "CNXN first");
                    f.send(AdbClient.AUTH, AdbClient.AUTH_TOKEN, 0, token);
                    AdbClient.Message sig = f.read(); check(sig.command == AdbClient.AUTH && sig.arg0 == AdbClient.AUTH_SIGNATURE, "signature");
                    f.send(AdbClient.AUTH, AdbClient.AUTH_TOKEN, 0, token); // pretend unknown
                    AdbClient.Message pk = f.read(); check(pk.arg0 == AdbClient.AUTH_RSAPUBLICKEY, "pubkey offered");
                    byte[] struct = structFromAuth(pk.data);
                    check(verify(struct, token, sig.data), "signature verifies with offered key");
                    f.send(AdbClient.CNXN, AdbClient.VERSION, 4096, "device::ro.product.model=Test;".getBytes());
                    AdbClient.Message open = f.read(); check(open.command == AdbClient.OPEN, "open");
                    check(new String(open.data, StandardCharsets.UTF_8).equals("shell:echo hi\0"), "open payload");
                    f.send(AdbClient.OKAY, 77, open.arg0, new byte[0]);
                    f.send(AdbClient.WRTE, 77, open.arg0, "hi\n".getBytes());
                    AdbClient.Message ok = f.read(); check(ok.command == AdbClient.OKAY && ok.arg0 == open.arg0 && ok.arg1 == 77, "client acks");
                    f.send(AdbClient.CLSE, 77, open.arg0, new byte[0]);
                    AdbClient.Message close = f.read(); check(close.command == AdbClient.CLSE, "client closes");
                } catch (Throwable e) { err.set(e); }
            });
            t.start();
            try (AdbClient c = new AdbClient(new AdbSocketTransport("127.0.0.1", server.getLocalPort(), 3000), key, "modify@test phone")) {
                c.connect(5000);
                check(c.banner().contains("Test"), "banner");
                check(c.shell("echo hi", 1024, 5000).equals("hi\n"), "shell output");
            }
            t.join(10000);
            if (err.get() != null) throw new AssertionError("fake adbd: " + err.get(), err.get());
        }

        // 2) Output cap, chunked data, and a refusal.
        err.set(null);
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread t = new Thread(() -> {
                try (Socket sock = server.accept()) {
                    Fake f = new Fake(sock);
                    f.read(); f.send(AdbClient.CNXN, AdbClient.VERSION, 4096, "device::".getBytes());
                    AdbClient.Message open = f.read();
                    f.send(AdbClient.OKAY, 5, open.arg0, new byte[0]);
                    for (int i = 0; i < 10; i++) { f.send(AdbClient.WRTE, 5, open.arg0, new byte[100]); f.read(); }
                    f.send(AdbClient.CLSE, 5, open.arg0, new byte[0]); f.read();
                    AdbClient.Message open2 = f.read();
                    f.send(AdbClient.CLSE, 0, open2.arg0, new byte[0]); // refused
                } catch (Throwable e) { err.set(e); }
            });
            t.start();
            try (AdbClient c = new AdbClient(new AdbSocketTransport("127.0.0.1", server.getLocalPort(), 3000), key, "x")) {
                c.connect(1000);
                String out = c.shell("big", 250, 5000);
                check(out.startsWith(new String(new byte[250])) && out.endsWith("…"), "capped at 250 bytes, marked truncated");
                try { c.shell("nope", 100, 5000); throw new AssertionError("refusal not detected"); }
                catch (IOException expected) { check(expected.getMessage().contains("refused"), "refused message"); }
            }
            t.join(10000);
            if (err.get() != null) throw new AssertionError("fake adbd: " + err.get(), err.get());
        }

        // 3) Malformed packets and rejected keys.
        for (int mode = 0; mode < 3; mode++) {
            final int m = mode; err.set(null);
            try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
                Thread t = new Thread(() -> {
                    try (Socket sock = server.accept()) {
                        Fake f = new Fake(sock); f.read();
                        if (m == 0) { byte[] bad = AdbClient.encode(AdbClient.CNXN, 0, 0, new byte[0]); bad[20] ^= 1; f.out.write(bad); f.out.flush(); }
                        else if (m == 1) { ByteBuffer b = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
                            b.putInt(AdbClient.WRTE).putInt(0).putInt(0).putInt(AdbClient.MAX_PEER_DATA + 1).putInt(0).putInt(~AdbClient.WRTE); f.out.write(b.array()); f.out.flush(); }
                        else { for (int i = 0; i < 3; i++) f.send(AdbClient.AUTH, AdbClient.AUTH_TOKEN, 0, token); f.read(); f.read(); Thread.sleep(300); }
                    } catch (Throwable e) { /* peer closes */ }
                });
                t.start();
                try (AdbClient c = new AdbClient(new AdbSocketTransport("127.0.0.1", server.getLocalPort(), 3000), key, "x")) {
                    try { c.connect(1000); throw new AssertionError("mode " + m + " should fail"); }
                    catch (IOException expected) { if (m == 2) check(expected instanceof AdbClient.Unauthorized, "rejected key is Unauthorized"); }
                }
                t.join(5000);
            }
        }
        try { key.sign(new byte[5]); throw new AssertionError("short token"); } catch (GeneralSecurityException expected) { }
        System.out.println("AdbClientTest OK");
    }

    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
}
