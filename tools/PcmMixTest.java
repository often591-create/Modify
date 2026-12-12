package com.often591.modify;

/** Surround-to-stereo folding, AAC sample-rate reduction and decimation on 16-bit PCM. */
public final class PcmMixTest {
    static int checks;
    static void check(boolean condition, String message) { checks++; if (!condition) throw new AssertionError(message); }
    static short at(byte[] b, int sample) { return (short) ((b[sample * 2] & 255) | (b[sample * 2 + 1] << 8)); }
    static void set(byte[] b, int sample, int v) { b[sample * 2] = (byte) v; b[sample * 2 + 1] = (byte) (v >> 8); }

    public static void main(String[] args) {
        // 5.1 (FL FR FC LFE BL BR): equal level everywhere stays the same level, LFE ignored.
        byte[] in = new byte[12 * 2], out = new byte[4 * 2];
        for (int f = 0; f < 2; f++) for (int c = 0; c < 6; c++) set(in, f * 6 + c, c == 3 ? 32000 : 1000);
        check(PcmMix.toStereo(in, in.length, 6, out) == 8, "two stereo frames");
        check(at(out, 0) == 1000 && at(out, 1) == 1000 && at(out, 2) == 1000, "level kept, LFE not folded: " + at(out, 0));
        // Only the front-left channel: appears only on the left.
        byte[] left = new byte[12], o = new byte[4];
        set(left, 0, 9000);
        PcmMix.toStereo(left, 12, 6, o);
        check(at(o, 0) > 0 && at(o, 1) == 0, "FL stays left");
        // Full-scale on every channel never wraps around.
        byte[] loud = new byte[16], lo = new byte[4];
        for (int c = 0; c < 8; c++) set(loud, c, 32767);
        PcmMix.toStereo(loud, 16, 8, lo);
        check(at(lo, 0) == 32767 && at(lo, 1) == 32767, "no overflow");
        byte[] quad = new byte[8], qo = new byte[4];
        set(quad, 2, 8000); // back-left of quad goes left
        PcmMix.toStereo(quad, 8, 4, qo);
        check(at(qo, 0) > 0 && at(qo, 1) == 0, "quad back-left");
        for (int n = 3; n <= 8; n++) {
            float l = 0, r = 0;
            for (int c = 0; c < n; c++) { float[] w = PcmMix.weights(c, n); l += w[0]; r += w[1]; }
            check(Math.abs(l - r) < 1e-4 && l > 0, "balanced weights for " + n + " channels");
        }
        try { PcmMix.toStereo(in, in.length, 2, out); check(false, "stereo input is not folded"); } catch (IllegalArgumentException expected) { checks++; }

        check(PcmMix.aacRate(48000) == 48000 && PcmMix.aacRate(44100) == 44100, "native rates");
        check(PcmMix.aacRate(96000) == 48000 && PcmMix.aacRate(88200) == 44100 && PcmMix.aacRate(192000) == 48000, "hi-res rates");
        check(PcmMix.aacRate(64000) == 32000 && PcmMix.aacRate(176400) == 44100, "integer reductions");
        check(PcmMix.aacRate(37800) == 0 && PcmMix.aacRate(7350) == 0 && PcmMix.aacRate(1000) == 0, "unsupported rates");

        byte[] stereo = new byte[4 * 4], half = new byte[2 * 4];
        int[] v = {100, -100, 300, -300, 1000, 2000, -1000, 0};
        for (int i = 0; i < v.length; i++) set(stereo, i, v[i]);
        check(PcmMix.decimate(stereo, stereo.length, 2, 2, half) == 8, "two frames out");
        check(at(half, 0) == 200 && at(half, 1) == -200 && at(half, 2) == 0 && at(half, 3) == 1000, "averaged per channel");
        check(PcmMix.decimate(stereo, 6, 2, 2, half) == 0, "incomplete group dropped");
        System.out.println("PcmMixTest: " + checks + " checks passed");
    }
}
