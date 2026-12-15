package com.often591.modify;

public final class BrightnessSafetyTest {
    private static int checks;
    private static void check(boolean ok) { checks++; if (!ok) throw new AssertionError("check " + checks); }
    public static void main(String[] args) {
        for (int mode : new int[]{-2,-1,0,1,2,99}) check(BrightnessSafety.validMode(mode) == (mode == 0 || mode == 1));
        for (float lux : new float[]{Float.NaN,Float.NEGATIVE_INFINITY,Float.POSITIVE_INFINITY,-1,0,0.01f,100,Float.MAX_VALUE})
            check(BrightnessSafety.validLux(lux) == (Float.isFinite(lux) && lux >= 0));
        for (int value : new int[]{-1,0,1,128,255,256,Integer.MAX_VALUE})
            check(BrightnessSafety.validBrightness(value) == (value >= 1 && value <= 255));
        for (int original : new int[]{-1,0,1,2}) for (int current : new int[]{-1,0,1,2}) for (boolean tried : new boolean[]{false,true})
            check(BrightnessSafety.shouldRestore(original,current,tried) == (original == 1 && current == 0 && tried));
        System.out.println("BrightnessSafetyTest: " + checks + " checks passed");
    }
}
