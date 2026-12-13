package com.often591.modify;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/** Opens ZIPs whose file names were written in a Chinese code page instead of UTF-8. */
final class ZipNames {
    private ZipNames() {}

    /** Callers must run {@link ZipSafety#check} first, which bounds the entry count and name bytes. */
    static ZipFile open(File file) throws IOException {
        try {
            ZipFile zip = new ZipFile(file);
            if (readable(zip)) return zip;
            zip.close();
        } catch (ZipException | IllegalArgumentException notUtf8) { /* try a Chinese code page */ }
        List<byte[]> raw = new ArrayList<>();
        try (ZipFile zip = new ZipFile(file, StandardCharsets.ISO_8859_1)) {
            for (Enumeration<? extends ZipEntry> all = zip.entries(); all.hasMoreElements();) {
                String name = all.nextElement().getName();
                boolean high = false, bytes = true;
                for (int i = 0; i < name.length(); i++) {
                    char c = name.charAt(i);
                    if (c > 0xff) bytes = false; else if (c > 0x7f) high = true;
                }
                if (high && bytes) raw.add(name.getBytes(StandardCharsets.ISO_8859_1));
            }
        } catch (IllegalArgumentException e) { throw new ZipException("ZIP 文件名编码无法识别"); }
        ZipFile zip;
        try { zip = new ZipFile(file, charset(raw)); }
        catch (IllegalArgumentException e) { throw new ZipException("ZIP 文件名编码无法识别"); }
        if (readable(zip)) return zip;
        zip.close();
        throw new ZipException("ZIP 文件名编码无法识别");
    }

    private static boolean readable(ZipFile zip) throws IOException {
        try {
            for (Enumeration<? extends ZipEntry> all = zip.entries(); all.hasMoreElements();)
                if (all.nextElement().getName().indexOf('\uFFFD') >= 0) return false;
            return true;
        } catch (IllegalArgumentException bad) { return false; }
    }

    /**
     * GBK hanzi never start with bytes A4–AF, while the most common Big5 (Traditional Chinese)
     * characters do; that separates Windows zips from Taiwan/Hong Kong and from the mainland.
     */
    static Charset charset(List<byte[]> names) {
        int pairs = 0, big5Lead = 0;
        for (byte[] name : names)
            for (int i = 0; i + 1 < name.length; i++) {
                int lead = name[i] & 255;
                if (lead < 0x81) continue;
                pairs++;
                if (lead >= 0xA4 && lead <= 0xAF) big5Lead++;
                i++;
            }
        if (pairs > 0 && big5Lead * 100 >= pairs * 15) {
            Charset big5 = Charset.forName("Big5");
            if (decodes(big5, names)) return big5;
        }
        return Charset.forName("GB18030");
    }

    private static boolean decodes(Charset charset, List<byte[]> names) {
        try {
            for (byte[] name : names) charset.newDecoder().decode(ByteBuffer.wrap(name));
            return true;
        } catch (CharacterCodingException e) { return false; }
    }
}
