package com.often591.modify;

import java.util.List;

public final class BluetoothCodecInfoTest {
    public static void main(String[] args) {
        // Format A (Android 12+ style), with a capabilities list that must be ignored.
        String a = "A2dpStateMachine\n mCodecStatus=BluetoothCodecStatus{mCodecConfig=BluetoothCodecConfig{codecName:AAC,mCodecType:1,"
                + "mCodecPriority:1000000,mSampleRate:0x00000002,mBitsPerSample:0x00000001,mChannelMode:0x00000002,mCodecSpecific1:0}, "
                + "mCodecsLocalCapabilities=[BluetoothCodecConfig{codecName:LDAC,mSampleRate:0x0000003f,mBitsPerSample:0x00000007}]}";
        List<BluetoothCodecInfo> r = BluetoothCodecInfo.parse(a);
        check(r.size() == 1, "one active config");
        check(r.get(0).codec.equals("AAC") && r.get(0).sampleRate == 48000 && r.get(0).bits == 16 && r.get(0).channels == 2, "AAC 48k/16/stereo");
        // Format B (older colon style), LDAC 96 kHz / 24 bit.
        List<BluetoothCodecInfo> b = BluetoothCodecInfo.parse("mCodecConfig:{codecName:LDAC,mSampleRate:0x8,mBitsPerSample:0x2,mChannelMode:0x2}");
        check(b.size() == 1 && b.get(0).sampleRate == 96000 && b.get(0).bits == 24, "LDAC 96k/24");
        // Multi-bit flags mean a capability set, not an active rate: reported as unknown (0).
        List<BluetoothCodecInfo> c = BluetoothCodecInfo.parse("mCodecConfig:{codecName:SBC,mSampleRate:0x3,mBitsPerSample:0x7,mChannelMode:0x3}");
        check(c.size() == 1 && c.get(0).sampleRate == 0 && c.get(0).bits == 0 && c.get(0).channels == 0, "multi-flag unknown");
        // Duplicates collapse; INVALID and garbage are skipped; null/huge are safe.
        check(BluetoothCodecInfo.parse(a + a).size() == 1, "dedupe");
        check(BluetoothCodecInfo.parse("mCodecConfig:{codecName:INVALID,mSampleRate:0x2}").isEmpty(), "invalid skipped");
        check(BluetoothCodecInfo.parse("mCodecConfig no close").isEmpty(), "unterminated");
        check(BluetoothCodecInfo.parse(null).isEmpty() && BluetoothCodecInfo.parse("").isEmpty(), "null/empty");
        check(BluetoothCodecInfo.parse(new String(new char[5 * 1024 * 1024])).isEmpty(), "oversize");
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 50; i++) many.append("mCodecConfig:{codecName:C").append(i).append(",mSampleRate:0x2}\n");
        check(BluetoothCodecInfo.parse(many.toString()).size() == 8, "bounded results");
    }

    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
}
