package com.often591.modify;

import java.io.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** Private, read-only observations. Never use a record to authorize an operation. */
final class DiagnosticRecord {
    static final int LIMIT = 2 * 1024 * 1024;
    static final String META = "Build/", PERM = "Permission/", OP = "AppOps/", COMPONENT = "Component/";
    final String pkg, signers;
    final long installed, sampled;
    final int uid;
    final TreeMap<String,String> values = new TreeMap<>();
    boolean opsComplete, componentsComplete;

    DiagnosticRecord(String pkg, int uid, long installed, long sampled, String certs) {
        if (!AccessPolicy.validPackage(pkg) || uid < 0 || installed <= 0 || sampled <= 0)
            throw new IllegalArgumentException();
        this.pkg = pkg;
        this.uid = uid;
        this.installed = installed;
        this.sampled = sampled;
        this.signers = certs;
    }

    boolean matches(DiagnosticRecord old) {
        return old != null && uid == old.uid && installed == old.installed && pkg.equals(old.pkg)
                && !signers.isEmpty() && signers.equals(old.signers);
    }

    void add(String key, String value) {
        if (values.size() >= 4096 || key.length() > 2048 || value.length() > 4096
                || values.putIfAbsent(key, value) != null) throw new IllegalArgumentException();
    }

    static final class Line {
        final String key, before, after;
        final boolean uncertain;
        Line(String key, String before, String after, boolean uncertain) {
            this.key = key;
            this.before = before;
            this.after = after;
            this.uncertain = uncertain;
        }
        boolean changed() { return !uncertain && !Objects.equals(before, after); }
    }

    List<Line> compare(DiagnosticRecord old) {
        if (old != null && !matches(old)) throw new IllegalArgumentException();
        TreeSet<String> keys = new TreeSet<>(values.keySet());
        if (old != null) keys.addAll(old.values.keySet());
        List<Line> result = new ArrayList<>();
        for (String key : keys) {
            String now = values.get(key), was = old == null ? now : old.values.get(key);
            // Never infer a removal from a partial inventory or an unavailable Shell session.
            boolean uncertain = "?".equals(now) || "?".equals(was)
                    || key.startsWith(OP) && (!opsComplete || old != null && !old.opsComplete)
                    || key.startsWith(COMPONENT) && (now == null && !componentsComplete
                    || was == null && old != null && !old.componentsComplete);
            result.add(new Line(key, was, now, uncertain));
        }
        return result;
    }

    private static byte[] digest(byte[] data, int size) {
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            hash.update(data, 0, size);
            return hash.digest();
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    byte[] encode() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(0x4d440101);
        out.writeUTF(pkg);
        out.writeInt(uid);
        out.writeLong(installed);
        out.writeLong(sampled);
        out.writeUTF(signers);
        out.writeBoolean(opsComplete);
        out.writeBoolean(componentsComplete);
        out.writeInt(values.size());
        for (Map.Entry<String,String> item : values.entrySet()) {
            out.writeUTF(item.getKey());
            out.writeUTF(item.getValue());
            if (bytes.size() > LIMIT - 32) throw new IOException();
        }
        out.write(digest(bytes.toByteArray(), bytes.size()));
        return bytes.toByteArray();
    }

    static DiagnosticRecord decode(byte[] data) throws IOException {
        int end = data.length - 32;
        if (end < 4 || data.length > LIMIT || !MessageDigest.isEqual(digest(data, end),
                Arrays.copyOfRange(data, end, data.length))) throw new IOException();
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data, 0, end));
        if (in.readInt() != 0x4d440101) throw new IOException();
        DiagnosticRecord row = new DiagnosticRecord(in.readUTF(), in.readInt(), in.readLong(),
                in.readLong(), in.readUTF());
        row.opsComplete = in.readBoolean();
        row.componentsComplete = in.readBoolean();
        int count = in.readInt();
        if (count < 0 || count > 4096) throw new IOException();
        for (int i = 0; i < count; i++) row.add(in.readUTF(), in.readUTF());
        if (in.available() != 0) throw new IOException();
        return row;
    }
}
