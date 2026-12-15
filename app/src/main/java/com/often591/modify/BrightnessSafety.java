package com.often591.modify;

/** Pure checks for brightness service inputs and conditional mode restoration. */
final class BrightnessSafety {
    static final int MANUAL = 0, AUTOMATIC = 1, UNKNOWN = -1;
    private BrightnessSafety() {}
    static boolean validMode(int mode) { return mode == MANUAL || mode == AUTOMATIC; }
    static boolean validLux(float lux) { return Float.isFinite(lux) && lux >= 0f; }
    static boolean validBrightness(int value) { return value >= 1 && value <= 255; }
    static boolean shouldRestore(int original, int current, boolean attemptedSwitch) {
        return attemptedSwitch && original == AUTOMATIC && current == MANUAL;
    }
}
