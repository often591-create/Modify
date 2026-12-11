package com.often591.modify;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Security regression fixtures for untrusted APK binary XML. Run with -Xmx64m. */
public final class ArchiveSecurityTest {
    private static int checks;
    private static final class Pool {
        final List<Integer> offsets = new ArrayList<>();
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int add(String text) throws IOException {
            int index = offsets.size(); offsets.add(bytes.size());
            int n = text.length();
            if (n >= 0x8000) { word(bytes, 0x8000 | n >>> 16); word(bytes, n & 0xffff); }
            else word(bytes, n);
            bytes.write(text.getBytes(StandardCharsets.UTF_16LE)); word(bytes, 0); return index;
        }
        byte[] chunk() throws IOException {
            int start = 28 + offsets.size() * 4;
            int size = (start + bytes.size() + 3) & ~3;
            ByteBuffer b = buffer(size); b.putShort((short)1).putShort((short)28).putInt(size)
                    .putInt(offsets.size()).putInt(0).putInt(0).putInt(start).putInt(0);
            for (int offset : offsets) b.putInt(offset);
            b.put(bytes.toByteArray()); return b.array();
        }
    }
    private static ByteBuffer buffer(int n) { return ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN); }
    private static void word(ByteArrayOutputStream out, int n) { out.write(n & 255); out.write(n >>> 8 & 255); }
    private static String repeated(int n, char c) { char[] a = new char[n]; Arrays.fill(a, c); return new String(a); }
    private static byte[] start(int name, int[][] attrs) {
        ByteBuffer b = buffer(36 + attrs.length * 20);
        b.putShort((short)0x102).putShort((short)16).putInt(b.capacity()).putInt(1).putInt(-1);
        b.putInt(-1).putInt(name).putShort((short)20).putShort((short)20).putShort((short)attrs.length)
                .putShort((short)0).putShort((short)0).putShort((short)0);
        for (int[] a : attrs) b.putInt(a[0]).putInt(a[1]).putInt(-1).putShort((short)8)
                .put((byte)0).put((byte)3).putInt(a[2]);
        return b.array();
    }
    private static byte[] end(int name) {
        return buffer(24).putShort((short)0x103).putShort((short)16).putInt(24).putInt(1).putInt(-1).putInt(-1).putInt(name).array();
    }
    private static byte[] xml(Pool p, byte[]... nodes) throws IOException {
        byte[] pool = p.chunk(); int total = 8 + pool.length; for (byte[] n : nodes) total += n.length;
        ByteBuffer b = buffer(total).putShort((short)3).putShort((short)8).putInt(total).put(pool);
        for (byte[] node : nodes) b.put(node); return b.array();
    }
    private static Pool ordinary() throws IOException {
        Pool p = new Pool(); p.add("manifest"); p.add("package"); p.add("com.example.safe"); return p;
    }
    private static void accept(byte[] raw) throws Exception {
        checks++; if (!ApkManifest.parse(raw).packageName.equals("com.example.safe")) throw new AssertionError("Wrong identity");
    }
    private static void reject(byte[] raw, String expected) throws Exception {
        checks++;
        try { ApkManifest.parse(raw); } catch (IOException e) {
            if (expected != null && !e.getMessage().contains(expected)) throw new AssertionError("Wrong rejection: " + e, e);
            return;
        }
        throw new AssertionError("Accepted malformed metadata, expected " + expected);
    }
    public static void main(String[] args) throws Exception {
        Pool base = ordinary(); accept(xml(base, start(0, new int[][]{{-1,1,2}}), end(0)));

        // <600 KB input previously decoded nearly 3.3 billion UTF-16 characters.
        Pool aliases = ordinary(); int huge = aliases.add(repeated(32760, 'z'));
        while (aliases.offsets.size() < 100000) aliases.offsets.add(aliases.offsets.get(huge));
        accept(xml(aliases, start(0, new int[][]{{-1,1,2}}), end(0)));

        // Distinct overlapping offsets defeat simple alias caching; aggregate budget must also hold.
        Pool overlap = ordinary(); int begin = overlap.bytes.size();
        byte[] shared = new byte[65536 + 2 * 300];
        Arrays.fill(shared, (byte)0x61);
        for (int i = 0; i < 300; i++) {
            shared[i*2] = (byte)0xff; shared[i*2 + 1] = 0x7f;
            shared[65536+i*2] = 0; shared[65536+i*2+1] = 0;
            overlap.offsets.add(begin + i*2);
        }
        overlap.bytes.write(shared);
        reject(xml(overlap, start(0, new int[][]{{-1,1,2}}), end(0)), "解码总量");

        Pool split = ordinary(); int splitKey = split.add("split"), longSplit = split.add(repeated(300000, 's'));
        reject(xml(split, start(0, new int[][]{{-1,1,2},{-1,splitKey,longSplit}}), end(0)), null);
        Pool config = ordinary(); int configKey = config.add("configForSplit"), longConfig = config.add(repeated(300000, 's'));
        reject(xml(config, start(0, new int[][]{{-1,1,2},{-1,configKey,longConfig}}), end(0)), null);
        Pool dependency = ordinary(); int dependencyKey = dependency.add("configForSplit"), module = dependency.add("feature_camera");
        checks++;
        if (!ApkManifest.parse(xml(dependency, start(0,new int[][]{{-1,1,2},{-1,dependencyKey,module}}),end(0))).configFor.equals("feature_camera"))
            throw new AssertionError("Unnamespaced configForSplit dependency ignored");

        Pool namespace = ordinary(); int hugeNs = namespace.add(repeated(300000, 'n'));
        int key = namespace.add("anything");
        reject(xml(namespace, start(0, new int[][]{{-1,1,2},{hugeNs,key,2}}), end(0)), "属性名");

        Pool mismatched = ordinary(); int app = mismatched.add("application");
        reject(xml(mismatched, start(0,new int[][]{{-1,1,2}}), end(app)), null);
        reject(xml(base, start(0,new int[][]{{-1,1,2}}), Arrays.copyOf(end(0), 8)), null);

        // Strict UTF-16 decoding must not replace an unpaired surrogate silently.
        Pool malformed = ordinary(); int off = malformed.bytes.size(); malformed.offsets.add(off);
        word(malformed.bytes, 1); word(malformed.bytes, 0xd800); word(malformed.bytes, 0);
        reject(xml(malformed, start(0,new int[][]{{-1,1,2}}), end(0)), "编码");
        System.out.println("ArchiveSecurityTest: " + checks + " bounded-memory and malformed-XML checks passed");
    }
}
