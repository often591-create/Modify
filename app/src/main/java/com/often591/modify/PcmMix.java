package com.often591.modify;

/**
 * Plain Java 16-bit little-endian PCM helpers, shared with host tests.
 * Surround audio is folded to stereo (WAV output stays mono/stereo), and sample
 * rates the AAC encoder does not accept are reduced by an exact integer factor.
 */
final class PcmMix {
    static final int MAX_CHANNELS = 8;
    /** Sample rates accepted by Android's AAC-LC encoder. */
    static final int[] AAC_RATES = {8000, 11025, 12000, 16000, 22050, 24000, 32000, 44100, 48000};

    private PcmMix() {}

    /** Gain of input channel {@code i} (of {@code n}) on the left and right output, WAVE/Android channel order. */
    static float[] weights(int i, int n) {
        if (n <= 2) return n == 1 ? new float[]{1, 1} : i == 0 ? new float[]{1, 0} : new float[]{0, 1};
        if (i == 0) return new float[]{1, 0};
        if (i == 1) return new float[]{0, 1};
        boolean centre = n == 3 || n >= 5;           // FL FR FC ... ; quad (4) has no centre
        if (centre && i == 2) return new float[]{0.7071f, 0.7071f};
        if (n >= 6 && i == 3) return new float[]{0, 0}; // LFE is not folded into stereo
        int first = centre ? (n >= 6 ? 4 : 3) : 2;      // first surround channel
        if (i < first) return new float[]{0, 0};
        int k = i - first;
        if (n == 7 && k == 0) return new float[]{0.5f, 0.5f}; // 6.1: back centre
        if (n == 7) k--;
        return k % 2 == 0 ? new float[]{0.7071f, 0} : new float[]{0, 0.7071f};
    }

    /** Folds interleaved frames of {@code channels} channels into stereo. Returns bytes written to {@code out}. */
    static int toStereo(byte[] in, int length, int channels, byte[] out) {
        if (channels < 3 || channels > MAX_CHANNELS) throw new IllegalArgumentException("channels");
        int frame = channels * 2, frames = length / frame;
        float[][] w = new float[channels][];
        float left = 0, right = 0;
        for (int c = 0; c < channels; c++) { w[c] = weights(c, channels); left += w[c][0]; right += w[c][1]; }
        for (int f = 0; f < frames; f++) {
            float l = 0, r = 0;
            for (int c = 0; c < channels; c++) {
                int p = f * frame + c * 2;
                short s = (short) ((in[p] & 255) | (in[p + 1] << 8));
                l += s * w[c][0]; r += s * w[c][1];
            }
            put(out, f * 4, l / left);
            put(out, f * 4 + 2, r / right);
        }
        return frames * 4;
    }

    /** The highest AAC rate reachable from {@code rate} by an integer factor 1..8, or 0 when none. */
    static int aacRate(int rate) {
        for (int factor = 1; factor <= 8; factor++) {
            if (rate % factor != 0) continue;
            int target = rate / factor;
            for (int ok : AAC_RATES) if (ok == target) return target;
        }
        return 0;
    }

    /** Averages each group of {@code factor} frames (a simple low-pass before decimation). */
    static int decimate(byte[] in, int length, int channels, int factor, byte[] out) {
        if (factor < 1 || channels < 1) throw new IllegalArgumentException("factor");
        int frame = channels * 2, groups = length / (frame * factor);
        for (int g = 0; g < groups; g++)
            for (int c = 0; c < channels; c++) {
                int sum = 0;
                for (int k = 0; k < factor; k++) {
                    int p = (g * factor + k) * frame + c * 2;
                    sum += (short) ((in[p] & 255) | (in[p + 1] << 8));
                }
                put(out, (g * channels + c) * 2, sum / (float) factor);
            }
        return groups * frame;
    }

    private static void put(byte[] out, int offset, float value) {
        int v = Math.round(value);
        if (v > Short.MAX_VALUE) v = Short.MAX_VALUE; else if (v < Short.MIN_VALUE) v = Short.MIN_VALUE;
        out[offset] = (byte) v; out[offset + 1] = (byte) (v >> 8);
    }
}
