package com.often591.modify;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Bounded binary XML reader for package identity, including standalone split APKs. */
final class ApkManifest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    static final int MAX_MANIFEST = 4 * 1024 * 1024;
    String packageName, split = "", configFor = "";
    long versionCode;
    int minSdk = 1;
    /** 0 until parsed; defaults to minSdk like Android; -1 for a preview codename. */
    int targetSdk;
    boolean feature;
    boolean splitRequired;
    boolean vendingSplitsRequired;
    String literalLabel = "";
    String requiredSplitTypes = "", splitTypes = "";
    final List<String> dependencies = new ArrayList<>();

    static ApkManifest read(File apk) throws IOException {
        ZipSafety.check(apk);
        try (ZipFile zip = new ZipFile(apk)) {
            ZipEntry entry = zip.getEntry("AndroidManifest.xml");
            if (entry == null || entry.getSize() < 8 || entry.getSize() > MAX_MANIFEST)
                throw new IOException("不是有效 APK，或清单过大");
            byte[] bytes;
            try (InputStream in = zip.getInputStream(entry)) { bytes = bounded(in, MAX_MANIFEST); }
            return parse(bytes);
        }
    }

    static byte[] bounded(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] buffer = new byte[8192];
        for (int n; (n = in.read(buffer)) != -1;) {
            if (n > limit - out.size()) throw new IOException("元数据超过安全读取上限");
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    static ApkManifest parse(byte[] bytes) throws IOException {
        try {
            if (bytes.length < 8 || bytes.length > MAX_MANIFEST) throw new IOException("APK 清单长度无效");
            ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            if (u16(b, 0) != 3 || u16(b, 2) != 8 || b.getInt(4) != bytes.length) throw new IOException("APK 清单不是 Android 二进制 XML");
            ApkManifest result = new ApkManifest(); String[] strings = null;
            java.util.ArrayDeque<String> elements = new java.util.ArrayDeque<>();
            boolean manifest = false, sdk = false, application = false; int depth = 0, nodes = 0;
            for (int pos = 8; pos < bytes.length;) {
                if (bytes.length - pos < 8) throw new IOException("清单块截断");
                int type = u16(b, pos), header = u16(b, pos + 2), size = b.getInt(pos + 4);
                if (header < 8 || size < header || size > bytes.length - pos) throw new IOException("清单块长度无效");
                int end = pos + size;
                if (type == 1) {
                    if (strings != null || manifest) throw new IOException("重复的清单字符串表");
                    strings = stringPool(b, pos, header, size);
                } else if (type == 0x102) {
                    if (strings == null || header != 16 || size < 36 || ++nodes > 20000) throw new IOException("清单节点无效");
                    String name = str(strings, b.getInt(pos + 20));
                    if (name.length() > 128 || depth > 256) throw new IOException("清单节点名或嵌套过大");
                    String elementNamespace = optional(strings, b.getInt(pos + 16));
                    if (elementNamespace.length() > 512) throw new IOException("清单命名空间过大");
                    int start = u16(b, pos + 24), step = u16(b, pos + 26), count = u16(b, pos + 28);
                    if (start < 20 || step < 20 || count > 4096 || (long)pos + 16 + start + (long)step * count > end)
                        throw new IOException("清单属性长度无效");
                    boolean root = name.equals("manifest") && depth == 0;
                    if (depth == 0 && !root) throw new IOException("清单根节点无效");
                    if (root && !elementNamespace.isEmpty()) throw new IOException("清单根命名空间无效");
                    if (root && manifest) throw new IOException("清单包含多个根节点");
                    if (root) manifest = true;
                    boolean usesSdk = depth == 1 && name.equals("uses-sdk");
                    if (usesSdk && sdk) throw new IOException("清单包含重复 uses-sdk");
                    if (usesSdk) sdk = true;
                    boolean app = depth == 1 && elementNamespace.isEmpty() && name.equals("application")
                            && "|manifest".equals(elements.peek());
                    if (app && application) throw new IOException("清单包含重复 application");
                    if (app) application = true;
                    boolean metadata = depth == 2 && elementNamespace.isEmpty() && name.equals("meta-data")
                            && "|application".equals(elements.peek());
                    String metadataName = "";
                    boolean metadataFalse = false, metadataResource = false;
                    Set<String> seen = new HashSet<>();
                    for (int i = 0; i < count; i++) {
                        int a = pos + 16 + start + step * i;
                        String ns = optional(strings, b.getInt(a));
                        String key = str(strings, b.getInt(a + 4));
                        if (ns.length() > 512 || key.length() > 256) throw new IOException("清单属性名过大");
                        if (!seen.add(ns + "|" + key)) throw new IOException("重复清单属性");
                        String value = attribute(b, strings, a);
                        int valueType = b.get(a + 15) & 0xff;
                        if (root) {
                            if (ns.isEmpty() && key.equals("package")) result.packageName = value;
                            if (ns.isEmpty() && key.equals("split")) result.split = value;
                            if (ANDROID.equals(ns) && key.equals("versionCode"))
                                result.versionCode = (result.versionCode & 0xffffffff00000000L) | unsigned(value);
                            if (ANDROID.equals(ns) && key.equals("versionCodeMajor"))
                                result.versionCode = (unsigned(value) << 32) | (result.versionCode & 0xffffffffL);
                            if (ANDROID.equals(ns) && key.equals("isFeatureSplit")) result.feature = !value.equals("0") && !value.equals("false");
                            if (ANDROID.equals(ns) && key.equals("isSplitRequired")) result.splitRequired = !value.equals("0") && !value.equals("false");
                            if (ANDROID.equals(ns) && key.equals("requiredSplitTypes")) result.requiredSplitTypes = value;
                            if (ANDROID.equals(ns) && key.equals("splitTypes")) result.splitTypes = value;
                            if (ns.isEmpty() && key.equals("configForSplit")) result.configFor = value;
                        }
                        if (usesSdk && ANDROID.equals(ns) && key.equals("minSdkVersion")) {
                            if (!value.matches("[0-9]{1,5}")) throw new IOException("不支持预览版 Android SDK 的 APK");
                            result.minSdk = Integer.parseInt(value);
                        }
                        if (usesSdk && ANDROID.equals(ns) && key.equals("targetSdkVersion"))
                            result.targetSdk = value.matches("[0-9]{1,5}") ? Integer.parseInt(value) : -1;
                        if (depth == 1 && name.equals("uses-split") && ANDROID.equals(ns) && key.equals("name")) {
                            if (value.length() > 256 || result.dependencies.size() >= 256 || !value.matches("[A-Za-z0-9_.]+")) throw new IOException("分包依赖标识或数量无效");
                            result.dependencies.add(value);
                        }
                        if (app && ANDROID.equals(ns) && key.equals("label") && valueType == 3)
                            result.literalLabel = literalLabel(value);
                        if (metadata && ANDROID.equals(ns)) {
                            if (key.equals("name") && valueType == 3) metadataName = value;
                            if (key.equals("value")) metadataFalse = valueType == 0x12 && b.getInt(a + 16) == 0;
                            if (key.equals("resource")) metadataResource = true;
                        }
                    }
                    // Resource-backed, absent, or ambiguously typed values cannot prove a base APK is complete.
                    // Accumulate the strictest declaration so a duplicate false cannot erase a previous true.
                    if (metadataName.equals("com.android.vending.splits.required"))
                        result.vendingSplitsRequired |= metadataResource || !metadataFalse;
                    elements.push(elementNamespace + "|" + name); depth++;
                } else if (type == 0x103) {
                    if (depth <= 0 || strings == null || header != 16 || size < 24) throw new IOException("清单节点不平衡或截断");
                    String name = str(strings, b.getInt(pos + 20)), ns = optional(strings, b.getInt(pos + 16));
                    if (name.length() > 128 || ns.length() > 512 || !elements.pop().equals(ns + "|" + name)) throw new IOException("清单结束节点不匹配");
                    depth--;
                }
                pos = end;
            }
            if (!manifest || depth != 0 || !UndoPolicy.packageName(result.packageName) ||
                    result.split.length() > 256 || result.configFor.length() > 256 || result.requiredSplitTypes.length() > 1024 || result.splitTypes.length() > 1024 ||
                    !result.split.matches("[A-Za-z0-9_.]*") || !result.configFor.matches("[A-Za-z0-9_.]*"))
                throw new IOException("APK 包名或分包标识无效");
            if (result.targetSdk == 0) result.targetSdk = result.minSdk;
            return result;
        } catch (IndexOutOfBoundsException | IllegalArgumentException e) { throw new IOException("APK 清单损坏", e); }
    }

    private static long unsigned(String value) throws IOException {
        try { long n = Long.parseLong(value); if (n < Integer.MIN_VALUE || n > 0xffffffffL) throw new NumberFormatException(); return n & 0xffffffffL; }
        catch (NumberFormatException e) { throw new IOException("APK 版本号无效"); }
    }
    private static String literalLabel(String value) {
        StringBuilder label = new StringBuilder(256);
        for (int i = 0, count = 0; i < value.length() && count < 256; count++) {
            int point = value.codePointAt(i); i += Character.charCount(point);
            // Labels are display text only; keep them on one line without splitting surrogate pairs.
            label.appendCodePoint(Character.isISOControl(point) || point == 0x2028 || point == 0x2029 ? ' ' : point);
        }
        return label.toString().trim();
    }
    private static int u16(ByteBuffer b, int p) { return b.getShort(p) & 0xffff; }
    private static String str(String[] values, int index) throws IOException {
        if (index < 0 || index >= values.length) throw new IOException("清单字符串索引无效");
        return values[index];
    }
    private static String optional(String[] values, int index) throws IOException { return index == -1 ? "" : str(values, index); }

    private static String attribute(ByteBuffer b, String[] strings, int pos) throws IOException {
        if (u16(b, pos + 12) != 8) throw new IOException("清单属性类型无效");
        int type = b.get(pos + 15) & 0xff, data = b.getInt(pos + 16);
        if (type == 3) return str(strings, data);
        if (type >= 0x10 && type <= 0x1f) return Integer.toString(data);
        // Resource references are not identity values. They cannot override typed manifest data.
        return "";
    }

    private static String[] stringPool(ByteBuffer b, int pos, int header, int size) throws IOException {
        if (header < 28) throw new IOException("字符串表头无效");
        int count = b.getInt(pos + 8), styles = b.getInt(pos + 12), flags = b.getInt(pos + 16), start = b.getInt(pos + 20);
        int styleStart = b.getInt(pos + 24);
        if (count < 0 || count > 100000 || styles < 0 || (long)header + 4L*(count+ (long)styles) > size
                || start < header + 4L*(count+(long)styles) || start > size || (styleStart != 0 && (styleStart < start || styleStart > size)))
            throw new IOException("字符串表范围无效");
        int end = pos + (styleStart == 0 ? size : styleStart); boolean utf8 = (flags & 0x100) != 0;
        String[] out = new String[count];
        java.util.Map<Integer, String> decoded = new java.util.HashMap<>();
        long decodedChars = 0;
        for (int i = 0; i < count; i++) {
            int offset = b.getInt(pos + header + i * 4);
            if (offset < 0 || offset >= end - pos - start) throw new IOException("字符串偏移无效");
            String cached = decoded.get(offset);
            if (cached != null) { out[i] = cached; continue; }
            int[] cursor = {pos + start + offset};
            int chars = length(b, cursor, end, utf8);
            int bytes = utf8 ? length(b, cursor, end, true) : chars * 2;
            int terminator = utf8 ? 1 : 2;
            if (chars > MAX_MANIFEST || bytes < 0 || bytes > end - cursor[0] - terminator) throw new IOException("字符串长度无效");
            decodedChars += chars;
            if (decodedChars > MAX_MANIFEST * 2L) throw new IOException("清单字符串解码总量过大");
            for (int j = 0; j < terminator; j++) if (b.get(cursor[0] + bytes + j) != 0) throw new IOException("字符串终止符缺失");
            try {
                out[i] = (utf8 ? StandardCharsets.UTF_8 : StandardCharsets.UTF_16LE).newDecoder()
                        .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                        .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(b.array(), cursor[0], bytes)).toString();
            } catch (java.nio.charset.CharacterCodingException e) { throw new IOException("清单字符串编码无效", e); }
            if (out[i].length() != chars) throw new IOException("字符串编码长度不一致");
            decoded.put(offset, out[i]);
        }
        return out;
    }

    private static int length(ByteBuffer b, int[] p, int end, boolean utf8) throws IOException {
        int unit = utf8 ? 1 : 2;
        if (p[0] > end - unit) throw new IOException("字符串长度截断");
        int n = utf8 ? b.get(p[0]) & 0xff : u16(b, p[0]); p[0] += unit;
        int mask = utf8 ? 0x80 : 0x8000;
        if ((n & mask) != 0) {
            if (p[0] > end - unit) throw new IOException("字符串长度截断");
            int next = utf8 ? b.get(p[0]) & 0xff : u16(b, p[0]); p[0] += unit;
            n = ((n & ~mask) << (utf8 ? 8 : 16)) | next;
        }
        return n;
    }
}
