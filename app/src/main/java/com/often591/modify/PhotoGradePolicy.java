package com.often591.modify;

final class PhotoGradePolicy {
    static final int MAX_BYTES = 8 * 1024 * 1024;
    static final long MAX_PIXELS = 2_000_000L;
    static final int MAX_EDGE = 2048;
    static int sample(int w, int h) {
        if (w <= 0 || h <= 0 || w > 32768 || h > 32768 || (long) w*h > 100_000_000L)
            throw new IllegalArgumentException("Invalid image dimensions");
        int s = 1;
        while (!fits((w+s-1)/s, (h+s-1)/s)) s *= 2;
        return s;
    }
    static boolean fits(int w, int h) {
        return w > 0 && h > 0 && w <= MAX_EDGE && h <= MAX_EDGE && (long) w*h <= MAX_PIXELS;
    }
    static boolean swaps(int orientation) { return orientation >= 5 && orientation <= 8; }
    // Raw pixel-edge coordinates to upright output coordinates, EXIF orientations 1..8.
    static float[] orientation(int o, int w, int h) {
        switch (o) {
            case 2: return new float[]{-1,0,w,0,1,0,0,0,1};
            case 3: return new float[]{-1,0,w,0,-1,h,0,0,1};
            case 4: return new float[]{1,0,0,0,-1,h,0,0,1};
            case 5: return new float[]{0,1,0,1,0,0,0,0,1};
            case 6: return new float[]{0,-1,h,1,0,0,0,0,1};
            case 7: return new float[]{0,-1,h,-1,0,w,0,0,1};
            case 8: return new float[]{0,1,0,-1,0,w,0,0,1};
            default: return new float[]{1,0,0,0,1,0,0,0,1};
        }
    }
}
