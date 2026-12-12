package com.often591.modify;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Bounded pre-install facts read from one APK: the signer certificates Android
 * will compare for this device's API level, the optional v3 rotation lineage, and
 * native libraries per ABI. Signatures are not verified here; Android's package
 * manager still verifies them during installation. A pre-check must therefore say
 * "unknown" instead of guessing whenever the block cannot be read unambiguously.
 */
final class ApkFacts {
    static final int V2_ID = 0x7109871a, V3_ID = 0xf05368c0, V31_ID = 0x1b93ad61;
    static final int PROOF_OF_ROTATION = 0x3ba06f8c;
    private static final int MAX_BLOCK = 16 * 1024 * 1024, MAX_ITEMS = 64, MAX_CERT = 64 * 1024, MAX_V1 = 1024 * 1024;

    /** Certificates are lower-case SHA-256 hex of the DER encoding, as Android compares DER bytes. */
    static final class Signers {
        final List<String> current; final List<String> lineage; final String scheme; final String unknown;
        /** Capability flags of each lineage certificate, as written in the v3 proof-of-rotation. */
        final Map<String, Integer> lineageFlags;
        private Signers(List<String> current, Lineage lineage, String scheme, String unknown) {
            this.current = current; this.scheme = scheme; this.unknown = unknown;
            this.lineage = Collections.unmodifiableList(new ArrayList<>(lineage.certs));
            this.lineageFlags = Collections.unmodifiableMap(new LinkedHashMap<>(lineage.flags));
        }
        static Signers known(List<String> current, Lineage lineage, String scheme) {
            TreeSet<String> sorted = new TreeSet<>(current);
            return new Signers(Collections.unmodifiableList(new ArrayList<>(sorted)), lineage, scheme, null);
        }
        static Signers unknown(String reason) {
            return new Signers(Collections.<String>emptyList(), new Lineage(), "", reason);
        }
        boolean known() { return unknown == null; }
    }

    /** Oldest certificate first; the last one is the current signer. */
    static final class Lineage {
        final List<String> certs = new ArrayList<>(); final Map<String, Integer> flags = new LinkedHashMap<>();
        boolean isEmpty() { return certs.isEmpty(); }
    }
    /** Lineage capability: the past certificate may update an app that has installed data. */
    static final int CAPABILITY_INSTALLED_DATA = 1;

    final Signers signers;
    /** ABI name to uncompressed bytes of lib/&lt;abi&gt;/*.so entries, in first-seen order. */
    final Map<String, Long> nativeBytes;

    private ApkFacts(Signers signers, Map<String, Long> nativeBytes) {
        this.signers = signers; this.nativeBytes = Collections.unmodifiableMap(nativeBytes);
    }

    static ApkFacts read(File apk, int deviceSdk) throws IOException {
        Map<String, Long> natives = new LinkedHashMap<>();
        List<byte[]> v1 = new ArrayList<>(); boolean v1Oversized = false;
        try (ZipFile zip = new ZipFile(apk)) {
            int count = 0;
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements();) {
                ZipEntry entry = e.nextElement();
                if (++count > ArchivePolicy.MAX_ENTRIES) throw new IOException("APK 条目过多");
                String name = entry.getName();
                if (!entry.isDirectory() && name.startsWith("lib/") && name.endsWith(".so")) {
                    int slash = name.indexOf('/', 4);
                    if (slash > 4 && slash < name.length() - 1 && name.indexOf('/', slash + 1) < 0) {
                        String abi = name.substring(4, slash);
                        long size = Math.max(0, entry.getSize());
                        Long before = natives.get(abi);
                        natives.put(abi, (before == null ? 0 : before) + size);
                    }
                }
                String upper = name.toUpperCase(Locale.ROOT);
                if (!entry.isDirectory() && upper.startsWith("META-INF/") && upper.indexOf('/', 9) < 0
                        && (upper.endsWith(".RSA") || upper.endsWith(".DSA") || upper.endsWith(".EC"))) {
                    if (entry.getSize() > MAX_V1 || v1.size() >= MAX_ITEMS) { v1Oversized = true; continue; }
                    try (InputStream in = zip.getInputStream(entry)) { v1.add(ApkManifest.bounded(in, MAX_V1)); }
                }
            }
        }
        Signers signers;
        try (RandomAccessFile file = new RandomAccessFile(apk, "r")) {
            signers = signers(file, deviceSdk, v1, v1Oversized);
        } catch (IOException | RuntimeException e) {
            signers = Signers.unknown("签名块无法读取：" + reason(e));
        }
        return new ApkFacts(signers, natives);
    }

    private static String reason(Exception e) {
        String message = e.getMessage();
        if (message == null || message.isEmpty()) message = e.getClass().getSimpleName();
        return message.length() > 160 ? message.substring(0, 160) : message;
    }

    static Signers signers(RandomAccessFile file, int sdk, List<byte[]> v1, boolean v1Oversized) throws IOException {
        Map<Integer, ByteBuffer> blocks = signingBlock(file);
        if (blocks == null) return v1(v1, v1Oversized);
        ByteBuffer v31 = blocks.get(V31_ID), v3 = blocks.get(V3_ID), v2 = blocks.get(V2_ID);
        if (sdk >= 33 && v31 != null) {
            Signers chosen = v3(v31.duplicate().order(ByteOrder.LITTLE_ENDIAN), sdk, "v3.1");
            if (chosen != null) return chosen;
        }
        if (sdk >= 28 && v3 != null) {
            Signers chosen = v3(v3.duplicate().order(ByteOrder.LITTLE_ENDIAN), sdk, "v3");
            if (chosen != null) return chosen;
            if (v2 == null) return Signers.unknown("v3 签名没有适用于 Android API " + sdk + " 的签名者");
        }
        if (v2 != null) return v2(v2.duplicate().order(ByteOrder.LITTLE_ENDIAN));
        if (v3 != null || v31 != null) return Signers.unknown("APK 只含本机版本不使用的签名方案");
        return v1(v1, v1Oversized);
    }

    /** Returns null when the file has no APK Signing Block (v1-only or unsigned). */
    static Map<Integer, ByteBuffer> signingBlock(RandomAccessFile file) throws IOException {
        long length = file.length();
        if (length < 22) throw new IOException("文件过短");
        int scan = (int) Math.min(length, 22 + 65535);
        byte[] tail = new byte[scan];
        file.seek(length - scan); file.readFully(tail);
        ByteBuffer t = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN);
        int eocd = -1;
        for (int i = scan - 22; i >= 0; i--) {
            if (t.getInt(i) == 0x06054b50 && (t.getShort(i + 20) & 0xffff) == scan - 22 - i) { eocd = i; break; }
        }
        if (eocd < 0) throw new IOException("找不到 ZIP 目录结尾");
        long cdOffset = t.getInt(eocd + 16) & 0xffffffffL;
        if (cdOffset == 0xffffffffL) throw new IOException("ZIP64 APK 的签名块暂不能预先读取");
        if (cdOffset > length - scan + eocd) throw new IOException("ZIP 目录偏移无效");
        if (cdOffset < 32) return null;
        byte[] footer = new byte[24];
        file.seek(cdOffset - 24); file.readFully(footer);
        ByteBuffer f = ByteBuffer.wrap(footer).order(ByteOrder.LITTLE_ENDIAN);
        if (f.getLong(8) != 0x20676953204b5041L || f.getLong(16) != 0x3234206b636f6c42L) return null;
        long size = f.getLong(0);
        if (size < 24 || size > MAX_BLOCK || size > cdOffset - 8) throw new IOException("APK 签名块长度无效");
        long start = cdOffset - size - 8;
        byte[] block = new byte[(int) (size + 8)];
        file.seek(start); file.readFully(block);
        ByteBuffer b = ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN);
        if (b.getLong(0) != size) throw new IOException("APK 签名块前后长度不一致");
        Map<Integer, ByteBuffer> pairs = new LinkedHashMap<>();
        int position = 8, end = block.length - 24, items = 0;
        while (position < end) {
            if (end - position < 12 || ++items > MAX_ITEMS) throw new IOException("APK 签名块条目无效");
            long pairLength = b.getLong(position);
            if (pairLength < 4 || pairLength > end - position - 8) throw new IOException("APK 签名块条目长度无效");
            int id = b.getInt(position + 8);
            ByteBuffer value = ByteBuffer.wrap(block, position + 12, (int) pairLength - 4).slice().order(ByteOrder.LITTLE_ENDIAN);
            if (pairs.put(id, value) != null && (id == V2_ID || id == V3_ID || id == V31_ID))
                throw new IOException("APK 签名块含重复的签名方案");
            position += 8 + (int) pairLength;
        }
        return pairs;
    }

    private static ByteBuffer prefixed(ByteBuffer source) throws IOException {
        if (source.remaining() < 4) throw new IOException("签名数据截断");
        int length = source.getInt();
        if (length < 0 || length > source.remaining()) throw new IOException("签名数据长度无效");
        ByteBuffer result = source.slice(); result.limit(length); result.order(ByteOrder.LITTLE_ENDIAN);
        source.position(source.position() + length);
        return result;
    }
    private static byte[] bytes(ByteBuffer source, int limit) throws IOException {
        ByteBuffer slice = prefixed(source);
        if (slice.remaining() > limit) throw new IOException("签名证书过大");
        byte[] out = new byte[slice.remaining()]; slice.get(out); return out;
    }
    static String sha256(byte[] value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value);
            StringBuilder hex = new StringBuilder(64);
            for (byte d : digest) hex.append(String.format(Locale.ROOT, "%02x", d & 0xff));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private static Signers v2(ByteBuffer block) throws IOException {
        try {
            ByteBuffer signers = prefixed(block);
            List<String> certs = new ArrayList<>(); int count = 0;
            while (signers.hasRemaining()) {
                if (++count > 10) throw new IOException("签名者过多");
                ByteBuffer signer = prefixed(signers);
                ByteBuffer signed = prefixed(signer);
                prefixed(signed); // digests
                ByteBuffer certificates = prefixed(signed);
                if (!certificates.hasRemaining()) throw new IOException("签名者没有证书");
                certs.add(sha256(bytes(certificates, MAX_CERT)));
            }
            if (certs.isEmpty()) throw new IOException("v2 签名没有签名者");
            return Signers.known(certs, new Lineage(), "v2");
        } catch (BufferUnderflowException e) { throw new IOException("v2 签名数据截断", e); }
    }

    /** Null when no signer covers this SDK, so the caller may fall back like Android does. */
    private static Signers v3(ByteBuffer block, int sdk, String scheme) throws IOException {
        try {
            ByteBuffer signers = prefixed(block);
            int count = 0;
            while (signers.hasRemaining()) {
                if (++count > 10) throw new IOException("签名者过多");
                ByteBuffer signer = prefixed(signers);
                ByteBuffer signed = prefixed(signer);
                int outerMin = signer.getInt(), outerMax = signer.getInt();
                if (sdk < outerMin || sdk > outerMax) continue;
                prefixed(signed); // digests
                ByteBuffer certificates = prefixed(signed);
                if (!certificates.hasRemaining()) throw new IOException("签名者没有证书");
                String cert = sha256(bytes(certificates, MAX_CERT));
                int innerMin = signed.getInt(), innerMax = signed.getInt();
                if (innerMin != outerMin || innerMax != outerMax) throw new IOException(scheme + " 签名的 SDK 范围前后不一致");
                Lineage lineage = new Lineage();
                ByteBuffer attributes = prefixed(signed);
                int seen = 0;
                while (attributes.hasRemaining()) {
                    if (++seen > MAX_ITEMS) throw new IOException("签名属性过多");
                    ByteBuffer attribute = prefixed(attributes);
                    if (attribute.getInt() == PROOF_OF_ROTATION) lineage = lineage(attribute);
                }
                if (!lineage.isEmpty() && !lineage.certs.get(lineage.certs.size() - 1).equals(cert))
                    throw new IOException("轮替记录的最后证书与当前签名证书不一致");
                return Signers.known(Collections.singletonList(cert), lineage, scheme);
            }
            return null;
        } catch (BufferUnderflowException e) { throw new IOException(scheme + " 签名数据截断", e); }
    }

    static Lineage lineage(ByteBuffer value) throws IOException {
        if (value.getInt() != 1) throw new IOException("不支持的轮替记录版本");
        Lineage out = new Lineage();
        while (value.hasRemaining()) {
            if (out.certs.size() >= MAX_ITEMS) throw new IOException("轮替记录过长");
            ByteBuffer node = prefixed(value);
            ByteBuffer signed = prefixed(node);
            String cert = sha256(bytes(signed, MAX_CERT));
            int flags = node.getInt();
            if (out.flags.containsKey(cert)) throw new IOException("轮替记录含重复证书");
            out.certs.add(cert); out.flags.put(cert, flags);
        }
        if (out.isEmpty()) throw new IOException("轮替记录为空");
        return out;
    }

    private static Signers v1(List<byte[]> blocks, boolean oversized) {
        if (oversized) return Signers.unknown("v1 签名文件过多或过大");
        if (blocks.isEmpty()) return Signers.unknown("APK 没有可识别的签名");
        try {
            CertificateFactory factory = CertificateFactory.getInstance("X.509");
            List<String> certs = new ArrayList<>();
            for (byte[] block : blocks) {
                Collection<? extends Certificate> chain = factory.generateCertificates(new java.io.ByteArrayInputStream(block));
                if (chain.size() != 1) return Signers.unknown("v1 签名含证书链，无法在安装前确定签名者");
                certs.add(sha256(chain.iterator().next().getEncoded()));
            }
            return Signers.known(certs, new Lineage(), "v1");
        } catch (Exception e) {
            return Signers.unknown("v1 签名证书无法读取：" + reason(e));
        }
    }
}
