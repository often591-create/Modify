package com.often591.modify;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the active A2DP codec configuration out of `dumpsys bluetooth_manager` text. Read-only. */
final class BluetoothCodecInfo {
    final String codec;
    final int sampleRate;
    final int bits;
    final int channels;

    private BluetoothCodecInfo(String codec, int sampleRate, int bits, int channels) {
        this.codec = codec; this.sampleRate = sampleRate; this.bits = bits; this.channels = channels;
    }

    private static final Pattern NAME = Pattern.compile("codecName:\\s*([A-Za-z0-9_ .+\\-]{1,32}?)\\s*[,}]");
    private static final Pattern RATE = Pattern.compile("mSampleRate:\\s*(0x[0-9a-fA-F]+|[0-9]+)");
    private static final Pattern BITS = Pattern.compile("mBitsPerSample:\\s*(0x[0-9a-fA-F]+|[0-9]+)");
    private static final Pattern CHAN = Pattern.compile("mChannelMode:\\s*(0x[0-9a-fA-F]+|[0-9]+)");
    private static final int MAX_DUMP = 4 * 1024 * 1024;
    private static final int MAX_RESULTS = 8;

    /** Active configurations only; capability lists ("Capabilities") are skipped. */
    static List<BluetoothCodecInfo> parse(String dump) {
        List<BluetoothCodecInfo> found = new ArrayList<>();
        if (dump == null || dump.length() > MAX_DUMP) return found;
        int from = 0;
        while (found.size() < MAX_RESULTS) {
            int at = dump.indexOf("mCodecConfig", from);
            if (at < 0) break;
            int end = dump.indexOf('}', at);
            from = at + 12;
            if (end < 0) break;
            String block = dump.substring(at, end + 1);
            Matcher n = NAME.matcher(block);
            if (!n.find()) continue;
            String name = n.group(1).trim();
            if (name.isEmpty() || name.equalsIgnoreCase("INVALID")) continue;
            BluetoothCodecInfo item = new BluetoothCodecInfo(name, rate(number(RATE, block)),
                    bits(number(BITS, block)), channels(number(CHAN, block)));
            boolean duplicate = false;
            for (BluetoothCodecInfo old : found) if (old.same(item)) duplicate = true;
            if (!duplicate) found.add(item);
        }
        return found;
    }

    private boolean same(BluetoothCodecInfo o) {
        return codec.equals(o.codec) && sampleRate == o.sampleRate && bits == o.bits && channels == o.channels;
    }

    private static long number(Pattern p, String text) {
        Matcher m = p.matcher(text);
        if (!m.find()) return -1;
        String v = m.group(1);
        try { return v.startsWith("0x") ? Long.parseLong(v.substring(2), 16) : Long.parseLong(v); }
        catch (NumberFormatException e) { return -1; }
    }

    /** BluetoothCodecConfig.SAMPLE_RATE_* bit flags (a single flag means the active rate). */
    static int rate(long flag) {
        if (flag == 0x1) return 44100;
        if (flag == 0x2) return 48000;
        if (flag == 0x4) return 88200;
        if (flag == 0x8) return 96000;
        if (flag == 0x10) return 176400;
        if (flag == 0x20) return 192000;
        return 0;
    }

    /** BITS_PER_SAMPLE_* flags. */
    static int bits(long flag) {
        if (flag == 0x1) return 16;
        if (flag == 0x2) return 24;
        if (flag == 0x4) return 32;
        return 0;
    }

    /** CHANNEL_MODE_* flags: 1 mono, 2 stereo. */
    static int channels(long flag) {
        if (flag == 0x1) return 1;
        if (flag == 0x2) return 2;
        return 0;
    }
}
