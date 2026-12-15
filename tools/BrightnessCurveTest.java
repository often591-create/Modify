package com.often591.modify;

/** Personal brightness curve: monotonic, learns from the user's choice, survives save and load. */
public final class BrightnessCurveTest {
    static int checks;
    static void check(boolean condition, String message) { checks++; if (!condition) throw new AssertionError(message); }

    public static void main(String[] args) {
        BrightnessCurve c = new BrightnessCurve();
        int last = 0;
        for (float lux : new float[]{0, 1, 5, 20, 60, 200, 700, 3000, 15000, 50000}) {
            int b = c.brightness(lux, 100);
            check(b >= last && b >= 1 && b <= 255, "monotonic at " + lux + ": " + b);
            last = b;
        }
        check(c.brightness(50, 50) < c.brightness(50, 100), "smaller scale is darker");
        check(c.brightness(50, 100) > 0 && c.brightness(0, 20) == 1, "never below 1");
        // The user finds 100 lux too bright and sets 20: the curve must now answer 20 there.
        c.learn(100, 20, 100);
        check(Math.abs(c.brightness(100, 100) - 20) <= 1, "learned value reproduced: " + c.brightness(100, 100));
        check(c.brightness(5000, 100) >= c.brightness(100, 100), "still monotonic after learning");
        check(c.brightness(3, 100) <= c.brightness(100, 100), "darker room not brighter after learning");
        // Learning under a scale of 50 means the screen should be 30, so the curve is 60 underneath.
        BrightnessCurve d = new BrightnessCurve();
        d.learn(300, 30, 50);
        check(Math.abs(d.brightness(300, 50) - 30) <= 1, "scaled learning: " + d.brightness(300, 50));
        // Save and load.
        BrightnessCurve e = BrightnessCurve.parse(c.text());
        check(e.text().equals(c.text()), "round trip");
        check(BrightnessCurve.parse("garbage").text().equals(new BrightnessCurve().text()), "bad text falls back");
        check(BrightnessCurve.parse(null).text().equals(new BrightnessCurve().text()), "null falls back");
        System.out.println("BrightnessCurveTest ok " + checks + " checks");
    }
}
