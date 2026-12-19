package com.often591.modify;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/** Streaming, read-only digests. A failed or cancelled read never returns a partial digest. */
final class FileIntegrity {
    static final class Result {
        final long bytes;
        final String sha256, sha512;
        Result(long bytes, String sha256, String sha512) {
            this.bytes = bytes; this.sha256 = sha256; this.sha512 = sha512;
        }
        boolean sameContent(Result other) {
            return other != null && !sha512.isEmpty() && bytes == other.bytes && sha256.equals(other.sha256)
                    && sha512.equals(other.sha512);
        }
    }
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    static Result read(InputStream in, BooleanSupplier cancelled, LongConsumer progress) throws IOException {
        return read(in,cancelled,progress,true);
    }
    static Result read(InputStream in, BooleanSupplier cancelled, LongConsumer progress, boolean strong) throws IOException {
        return readPrefixed(in,cancelled,progress,strong,null,0,null);
    }

    // A batch owns its scratch buffer. Feed the bytes used for detection directly to both digests.
    static Result readPrefixed(InputStream in, BooleanSupplier cancelled, LongConsumer progress,
                               boolean strong, byte[] prefix, int used, byte[] scratch) throws IOException {
        check(cancelled);
        MessageDigest a = digest("SHA-256"), b = strong ? digest("SHA-512") : null;
        long total = used;
        if (used > 0) {
            a.update(prefix,0,used);
            if (strong) b.update(prefix,0,used);
            progress.accept(total);
        }
        // Start with one small block. Grow only after actually reading beyond it.
        byte[] buffer = scratch == null ? new byte[4096] : scratch;
        while (true) {
            check(cancelled);
            int n = in.read(buffer);
            if (n == -1) break;
            if (n == 0) {
                int one = in.read();
                if (one == -1) break;
                buffer[0] = (byte) one; n = 1;
            }
            check(cancelled);
            if (Long.MAX_VALUE - total < n) throw new IOException("File size overflow");
            a.update(buffer, 0, n); if(b!=null)b.update(buffer, 0, n);
            total += n;
            progress.accept(total);
            if (scratch == null && buffer.length == 4096 && total >= 8192) buffer = new byte[128 * 1024];
        }
        check(cancelled);
        return new Result(total, hex(a.digest()), b==null?"":hex(b.digest()));
    }
    static String expected(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.length() != 64 && s.length() != 128) return null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!(c >= '0' && c <= '9' || c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F')) return null;
        }
        return s.toLowerCase(Locale.ROOT);
    }
    /** Explicit import only. The ordinary expected-digest field still rejects filenames. */
    static final class Entry {
        final int number;
        final String digest,name;
        final boolean equal;
        boolean duplicate,conflict;
        Entry(int number,String[] fields,Result a){
            this.number=number;
            digest=fields==null?null:fields[0];
            name=fields==null?null:fields[1];
            equal=digest!=null&&matches(a,digest);
        }
        String label(){return "SHA-"+(digest.length()*4)+" · "+name;}
    }
    static final class Identity {
        final java.util.List<Entry> entries=new java.util.ArrayList<>();
        int mask;
        boolean mismatch,conflict;
        // Conflicts take precedence over a matching digest, even across algorithms.
        int state(){return conflict?3:mismatch?2:mask==3?0:1;}
    }
    static java.util.Map<String,Identity> identities(Review review){
        java.util.Map<String,Identity> groups=new java.util.LinkedHashMap<>();
        for(Entry row:review.rows)if(row.digest!=null){
            Identity id=groups.computeIfAbsent(row.name,k->new Identity());
            id.entries.add(row);
            id.mask|=row.digest.length()==64?1:2;
            id.mismatch|=!row.equal;id.conflict|=row.conflict;
        }
        return groups;
    }
    static final class Review {
        int valid,invalid,duplicates,conflicts;
        final java.util.List<Entry> rows=new java.util.ArrayList<>();
        final java.util.List<String> matches=new java.util.ArrayList<>();
    }
    static Review review(Result a,String text){
        if(text.length()>262144||text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>262144)return null;
        Review review=new Review();
        String[] lines=text.split("\\r?\\n",502);
        if(lines.length>501||lines.length==501&&!lines[500].isEmpty())return null;
        java.util.Map<String,java.util.Set<String>> groups=new java.util.HashMap<>();
        int number=0;
        for(String line:lines){
            number++;
            if(number==1&&line.startsWith("\uFEFF"))line=line.substring(1);
            if(line.trim().isEmpty())continue;
            Entry row=new Entry(number,checksumLine(line),a);
            review.rows.add(row);
            if(row.digest==null){review.invalid++;continue;}
            review.valid++;
            java.util.Set<String> seen=groups.computeIfAbsent(row.label(),k->new java.util.HashSet<>());
            if(!seen.add(row.digest)){row.duplicate=true;review.duplicates++;}
        }
        // A later row can invalidate a previously matching entry.
        for(Entry row:review.rows){
            if(row.digest==null)continue;
            if(groups.get(row.label()).size()>1){row.conflict=true;review.conflicts++;}
            else if(row.equal)review.matches.add(row.label());
        }
        return review;
    }
    private static final java.util.regex.Pattern CHECKSUM=java.util.regex.Pattern.compile(
            "^([0-9a-fA-F]{64}|[0-9a-fA-F]{128}) [ *]([^\\p{C}\\p{Zl}\\p{Zp}]{1,512})$");
    static String[] checksumLine(String text){
        if(text==null||text.length()>1024||text.indexOf('\n')>=0||text.indexOf('\r')>=0)return null;
        java.util.regex.Matcher m=CHECKSUM.matcher(text);
        if(!m.matches()||m.group(2).trim().isEmpty())return null;
        return new String[]{expected(m.group(1)),m.group(2)};
    }
    static boolean matches(Result result, String raw) {
        String s = expected(raw);
        return result != null && s != null && (s.length() == 64 ? result.sha256 : result.sha512).equals(s);
    }
    private static void check(BooleanSupplier cancelled) throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted() || cancelled.getAsBoolean()) throw new InterruptedIOException("Cancelled");
    }
    static MessageDigest digest(String name) {
        try { return MessageDigest.getInstance(name); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(name, e); }
    }
    static String hex(byte[] value) {
        char[] out = new char[value.length * 2];
        for (int i = 0; i < value.length; i++) {
            int n = value[i] & 255; out[i * 2] = HEX[n >>> 4]; out[i * 2 + 1] = HEX[n & 15];
        }
        return new String(out);
    }
}
