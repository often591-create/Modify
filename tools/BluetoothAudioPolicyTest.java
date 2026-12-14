package com.often591.modify;

public final class BluetoothAudioPolicyTest {
    public static void main(String[] args) {
        for (int type = -1; type <= 40; type++) {
            String expected = type == 7 ? "SCO" : type == 8 ? "A2DP" : type == 23 ? "ASHA"
                    : type == 26 || type == 27 || type == 30 ? "LE Audio" : null;
            if (!java.util.Objects.equals(expected, BluetoothAudioPolicy.profile(type)))
                throw new AssertionError(type);
        }
        check(null, "?");
        check(new int[0], "?");
        check(new int[]{0, -1}, "?");
        check(new int[]{48000, 44100, 48000, 0}, "44100, 48000 Hz");
    }

    private static void check(int[] input, String expected) {
        if (!expected.equals(BluetoothAudioPolicy.values(input, "?", " Hz")))
            throw new AssertionError(expected);
    }
}
