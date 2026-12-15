package com.often591.modify;

/** Ambient light (lux) to screen brightness (1..255), learned from the user's own manual adjustments. */
final class BrightnessCurve {
    static final float[] LUX = {0f, 3f, 10f, 30f, 100f, 300f, 1000f, 5000f, 20000f};
    // Starting curve, deliberately darker than most phones' stock auto-brightness.
    static final int[] START = {1, 3, 8, 20, 42, 75, 120, 185, 255};
    private final int[] value = START.clone();

    static BrightnessCurve parse(String text) {
        BrightnessCurve c = new BrightnessCurve();
        if (text == null) return c;
        String[] p = text.split(",");
        if (p.length != c.value.length) return c;
        int[] v = new int[p.length];
        try { for (int i = 0; i < p.length; i++) v[i] = Math.max(1, Math.min(255, Integer.parseInt(p[i].trim()))); }
        catch (NumberFormatException bad) { return c; }
        System.arraycopy(v, 0, c.value, 0, v.length);
        return c;
    }

    String text() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < value.length; i++) b.append(i == 0 ? "" : ",").append(value[i]);
        return b.toString();
    }

    private static float pos(float lux) { return (float) Math.log1p(Math.max(0f, lux)); }

    /** Segment index and fraction inside it for this light level. */
    private static float locate(float lux) {
        float x = pos(lux);
        if (x <= pos(LUX[0])) return 0f;
        for (int i = 0; i + 1 < LUX.length; i++) {
            float a = pos(LUX[i]), b = pos(LUX[i + 1]);
            if (x <= b) return i + (x - a) / (b - a);
        }
        return LUX.length - 1;
    }

    /** Curve value for this light level, before the overall dimming scale. */
    float at(float lux) {
        float t = locate(lux);
        int i = Math.min((int) t, value.length - 2);
        float w = t - i;
        return value[i] * (1 - w) + value[i + 1] * w;
    }

    /** Final brightness 1..255; scalePercent 20..100 darkens everything evenly. */
    int brightness(float lux, int scalePercent) {
        int s = Math.max(20, Math.min(100, scalePercent));
        return Math.max(1, Math.min(255, Math.round(at(lux) * s / 100f)));
    }

    /** The user set {@code brightness} at this light level: bend the curve so it would have chosen that. */
    void learn(float lux, int brightness, int scalePercent) {
        int s = Math.max(20, Math.min(100, scalePercent));
        float wanted = Math.max(1, Math.min(255, brightness * 100f / s));
        float t = locate(lux);
        int i = Math.min((int) t, value.length - 2);
        float w = t - i;
        float delta = wanted - at(lux);
        float n = (1 - w) * (1 - w) + w * w;
        value[i] = clamp(value[i] + delta * (1 - w) / n);
        value[i + 1] = clamp(value[i + 1] + delta * w / n);
        // a brighter room never gets a darker screen
        for (int j = i + 2; j < value.length; j++) value[j] = Math.max(value[j], value[j - 1]);
        for (int j = i; j >= 0; j--) value[j] = Math.min(value[j], value[j + 1]);
    }

    private static int clamp(float v) { return Math.max(1, Math.min(255, Math.round(v))); }
}
