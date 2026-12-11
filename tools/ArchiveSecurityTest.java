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
        // Optional fourth value is the binary XML Res_value type; three-value fixtures are strings.
        for (int[] a : attrs) b.putInt(a[0]).putInt(a[1]).putInt(-1).putShort((short)8)
                .put((byte)0).put((byte)(a.length > 3 ? a[3] : 3)).putInt(a[2]);
        return b.array();
    }
    private static byte[] end(int name) {
        return buffer(24).putShort((short)0x103).putShort((short)16).putInt(24).putInt(1).putInt(-1).putInt(-1).putInt(name).array();
    }
    private static byte[] namespaced(byte[] node, int namespace) {
        ByteBuffer.wrap(node).order(ByteOrder.LITTLE_ENDIAN).putInt(16, namespace); return node;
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
    private static void check(boolean value, String reason) {
        checks++; if (!value) throw new AssertionError(reason);
    }
    private static byte[] application(Pool p, int app, int[][] attrs, byte[]... children) throws IOException {
        byte[][] nodes = new byte[children.length + 4][];
        nodes[0] = start(0, new int[][]{{-1,1,2}}); nodes[1] = start(app, attrs);
        System.arraycopy(children, 0, nodes, 2, children.length);
        nodes[nodes.length - 2] = end(app); nodes[nodes.length - 1] = end(0);
        return xml(p, nodes);
    }
    /** Minimal binary XML fixture for the production ZIP reader; full Android installation is separate. */
    static byte[] splitMetadataFixture(boolean required, String split) throws IOException {
        Pool p = ordinary();
        int app = p.add("application"), meta = p.add("meta-data"), android = p.add("http://schemas.android.com/apk/res/android");
        int name = p.add("name"), value = p.add("value"), flag = p.add("com.android.vending.splits.required");
        int splitKey = p.add("split"), splitValue = p.add(split), feature = p.add("isFeatureSplit"), version = p.add("versionCode");
        int[][] root = split.isEmpty() ? new int[][]{{-1,1,2},{android,version,1,0x10}}
                : new int[][]{{-1,1,2},{android,version,1,0x10},{-1,splitKey,splitValue},{android,feature,1,0x12}};
        return xml(p, start(0,root), start(app,new int[0][]),
                start(meta,new int[][]{{android,name,flag},{android,value,required ? 1 : 0,0x12}}),end(meta),end(app),end(0));
    }
    private static void metadataTests() throws Exception {
        Pool p = ordinary();
        int app = p.add("application"), meta = p.add("meta-data"), activity = p.add("activity");
        int android = p.add("http://schemas.android.com/apk/res/android"), other = p.add("https://example.invalid/other");
        int name = p.add("name"), value = p.add("value"), resource = p.add("resource"), label = p.add("label");
        int flag = p.add("com.android.vending.splits.required"), falseText = p.add("false"), otherFlag = p.add("com.example.unrelated");
        int[][] empty = new int[0][];
        ApkManifest absent = ApkManifest.parse(application(p, app, empty));
        check(!absent.vendingSplitsRequired && absent.literalLabel.isEmpty(), "Absent optional metadata must remain empty");

        for (int bool : new int[]{0, 1, -1}) {
            ApkManifest parsed = ApkManifest.parse(application(p, app, empty,
                    start(meta, new int[][]{{android,name,flag},{android,value,bool,0x12}}), end(meta)));
            check(parsed.vendingSplitsRequired == (bool != 0), "Typed boolean metadata interpreted incorrectly: " + bool);
        }
        for (int[] typed : new int[][]{{1,0x7f010001},{7,0x7f010001},{0x10,0},{0x11,0},{3,falseText},{4,0},{0,0},{0xff,0}}) {
            ApkManifest parsed = ApkManifest.parse(application(p, app, empty,
                    start(meta, new int[][]{{android,value,typed[1],typed[0]},{android,name,flag}}), end(meta)));
            check(parsed.vendingSplitsRequired, "Only typed boolean false may disable the required flag: " + typed[0]);
        }
        check(ApkManifest.parse(application(p, app, empty,
                start(meta, new int[][]{{android,name,flag}}), end(meta))).vendingSplitsRequired, "Missing value must be conservative");
        check(ApkManifest.parse(application(p, app, empty,
                start(meta, new int[][]{{android,name,flag},{other,value,0,0x12}}), end(meta))).vendingSplitsRequired,
                "Foreign namespace value cannot prove false");
        check(ApkManifest.parse(application(p, app, empty,
                start(meta, new int[][]{{android,name,flag},{android,value,0,0x12},{android,resource,0x7f010001,1}}), end(meta))).vendingSplitsRequired,
                "Resource-backed metadata remains unresolved even with a false value");

        byte[] required = start(meta, new int[][]{{android,name,flag},{android,value,1,0x12}});
        byte[] optional = start(meta, new int[][]{{android,name,flag},{android,value,0,0x12}});
        check(ApkManifest.parse(application(p, app, empty, required, end(meta), optional, end(meta))).vendingSplitsRequired,
                "Later false must not erase true");
        check(ApkManifest.parse(application(p, app, empty, optional, end(meta), required, end(meta))).vendingSplitsRequired,
                "Later true must remain required");
        check(!ApkManifest.parse(application(p, app, empty, optional, end(meta), optional, end(meta))).vendingSplitsRequired,
                "Repeated explicit false stays false");

        for (int[][] attributes : new int[][][]{{{-1,name,flag},{android,value,1,0x12}},
                {{other,name,flag},{android,value,1,0x12}}, {{android,name,otherFlag},{android,value,1,0x12}},
                {{android,name,0x7f010001,1},{android,value,1,0x12}}}) {
            check(!ApkManifest.parse(application(p, app, empty, start(meta, attributes), end(meta))).vendingSplitsRequired,
                    "Only the literal Android namespaced metadata name must match");
        }
        check(!ApkManifest.parse(xml(p, start(0,new int[][]{{-1,1,2}}), required, end(meta), end(0))).vendingSplitsRequired,
                "Metadata outside application must be ignored");
        check(!ApkManifest.parse(application(p, app, empty, start(activity,empty), required, end(meta), end(activity))).vendingSplitsRequired,
                "Activity metadata must not be mistaken for application metadata");
        check(!ApkManifest.parse(application(p, app, empty, namespaced(required.clone(),other), namespaced(end(meta),other))).vendingSplitsRequired,
                "Foreign namespace element must be ignored");
        check(!ApkManifest.parse(xml(p, start(0,new int[][]{{-1,1,2}}), namespaced(start(app,empty),other),
                required,end(meta),namespaced(end(app),other),end(0))).vendingSplitsRequired,
                "Foreign namespace application must be ignored");
        reject(xml(p, start(0,new int[][]{{-1,1,2}}), start(app,empty), end(app), start(app,empty), end(app), end(0)), "重复 application");
        byte[] badType = required.clone(); ByteBuffer.wrap(badType).order(ByteOrder.LITTLE_ENDIAN).putShort(36 + 20 + 12, (short)7);
        reject(application(p,app,empty,badType,end(meta)), "属性类型");

        int literal = p.add("本地安装器"), huge = p.add(repeated(300000,'l'));
        int emoji = p.add(repeated(255,'x') + "\ud83d\udcf1tail"), multiline = p.add("  第一行\n第二行\u2028第三行  ");
        check(ApkManifest.parse(application(p,app,new int[][]{{android,label,literal}})).literalLabel.equals("本地安装器"), "Literal label lost");
        check(ApkManifest.parse(application(p,app,new int[][]{{android,label,huge}})).literalLabel.equals(repeated(256,'l')), "Label must be bounded at 256 code points");
        String boundedEmoji = ApkManifest.parse(application(p,app,new int[][]{{android,label,emoji}})).literalLabel;
        check(boundedEmoji.codePointCount(0,boundedEmoji.length()) == 256 && boundedEmoji.endsWith("\ud83d\udcf1"), "Label truncated a surrogate pair");
        check(ApkManifest.parse(application(p,app,new int[][]{{android,label,multiline}})).literalLabel.equals("第一行 第二行 第三行"), "Label must stay on one line");
        check(ApkManifest.parse(application(p,app,new int[][]{{android,label,0x7f010001,1}})).literalLabel.isEmpty(), "Resource labels must not be resolved");
        check(ApkManifest.parse(application(p,app,new int[][]{{other,label,literal}})).literalLabel.isEmpty(), "Foreign namespace label must be ignored");
        check(ApkManifest.parse(application(p,app,empty,start(activity,new int[][]{{android,label,literal}}),end(activity))).literalLabel.isEmpty(), "Activity label must not replace application label");
        check(ApkManifest.parse(xml(p,start(0,new int[][]{{-1,1,2},{android,label,literal}}),end(0))).literalLabel.isEmpty(), "Manifest root label must not be used");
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
        metadataTests();
        System.out.println("ArchiveSecurityTest: " + checks + " bounded-memory and malformed-XML checks passed");
    }
}
