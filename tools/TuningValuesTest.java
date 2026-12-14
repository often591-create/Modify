package com.often591.modify;

/** Existing v0.5 journal values must still parse strictly after the tuning UI is removed. */
public final class TuningValuesTest {
    private static int assertions;
    private static void check(boolean value) { assertions++; if (!value) throw new AssertionError("Assertion " + assertions); }
    private static void rejects(Runnable task) {
        assertions++;
        try { task.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("Accepted unsafe input: " + assertions);
    }
    public static void main(String[] args) {
        check(TuningValues.originalOverride("size", "Physical size: 1080x2400\n").equals("reset"));
        check(TuningValues.originalOverride("size", "Physical size: 1080x2400\nOverride size: 900x2000\n").equals("900x2000"));
        check(TuningValues.originalOverride("density", "Physical density: 440\r\nOverride density: 420\r\n").equals("420"));
        rejects(() -> TuningValues.originalOverride("size", "Error: permission denied\nPhysical size: 1080x2400"));
        rejects(() -> TuningValues.originalOverride("density", "Physical density: 440\nOverride density: 420\nOverride density: 430"));
        rejects(() -> TuningValues.originalOverride("size", "Physical size: 1080x2400\nOverride size: 1x0"));
        rejects(() -> TuningValues.originalOverride("size", "Override size: 900x2000"));
        check(TuningValues.physical("size", "Physical size: 1080x2400\nOverride size: 900x2000\n").equals("1080x2400"));
        rejects(() -> TuningValues.originalOverride("size", "Physical size: 1080x2400\nOverride size: 420;reboot"));
        rejects(() -> TuningValues.originalOverride("density", "Physical density: 440\nOverride density: 71"));
        // A successful shell exit is not proof that the snapshot is complete or unambiguous.
        rejects(() -> TuningValues.originalOverride("size", "Physical size: 1080x2400\nOverride size: 900x2000\nOverride size:"));
        rejects(() -> TuningValues.originalOverride("size", "Physical size: 1080x2400\nPhysical size:"));
        rejects(() -> TuningValues.originalOverride("size", "Physical size: 1080x2400\nOverride size"));
        rejects(() -> TuningValues.originalOverride("size", "Physical size: 1080x2400\n[output truncated]"));
        rejects(() -> TuningValues.originalOverride("size", "Physical size: 1080x2400\nOverride density: 420"));
        rejects(() -> TuningValues.originalOverride("size", "Physical size: 1080x2400\nDisplay 2:"));
        rejects(() -> TuningValues.originalOverride("size", "Physical size: 1080x2400\n Override size: 900x2000"));
        rejects(() -> TuningValues.originalOverride("size", "Physical size: 1080x2400\nOverride size: 900x2000\u0000"));
        rejects(() -> TuningValues.physical("size", "Physical size: 1080x2400\nOverride size: 900x2000\nOverride size:"));
        rejects(() -> TuningValues.originalOverride("density", null));
        rejects(() -> TuningValues.originalOverride("density", "Physical density: 440\n" + new String(new char[8192])));
        check(TuningValues.originalOverride("size", "Physical size: 1080x2400\rOverride size: 900x2000\r").equals("900x2000"));
        check(TuningValues.originalOverride("density", "\nPhysical density: 440 \t\n\t\n").equals("reset"));
        check(TuningValues.originalOverride("density", "Physical density: 440\nOverride density: 420").equals("420"));
        check(TuningValues.displayValue("size", "reset"));
        check(TuningValues.displayValue("density", "reset"));
        check(TuningValues.displayValue("density", "72"));
        check(!TuningValues.displayValue("density", "000420"));
        check(!TuningValues.displayValue("size", "1080x2400\nreboot"));
        check(!TuningValues.displayValue("anything", "reset"));
        check(!TuningValues.displayValue("size", "99999x99999"));
        check(TuningValues.numericSetting("null") == null);
        check(TuningValues.numericSetting("1.00e-1").equals("1.00e-1"));
        rejects(() -> TuningValues.numericSetting("Infinity"));
        rejects(() -> TuningValues.numericSetting("NaN"));
        rejects(() -> TuningValues.numericSetting("-1"));
        rejects(() -> TuningValues.numericSetting("1;settings"));
        check(TuningValues.state("restored\n1234\nOK").equals("restored"));
        check(TuningValues.state("Success\n1234").equals("unknown"));
        check(TuningValues.token("0123456789abcdef0123456789abcdef"));
        check(!TuningValues.token("../0123456789abcdef0123456789abcd"));
        System.out.println("TuningValuesTest: " + assertions + " assertions passed");
    }
}
