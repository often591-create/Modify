package com.often591.modify;

public final class FeedbackPolicyTest {
    private static int checks;
    private static void check(boolean condition) {
        checks++;
        if (!condition) throw new AssertionError("check " + checks);
    }
    public static void main(String[] args) {
        String report = FeedbackPolicy.report("1.0.9", 29, "16", 36, "vivo", "V2419A",
                FeedbackPolicy.Category.SHIZUKU_AUTH_FAILED, "\u56de\u5831\r\nFailed");
        check(report.equals("Modify: 1.0.9 (29)\nAndroid: 16 (API 36)\nDevice: vivo / V2419A\nSummary: SHIZUKU_AUTH_FAILED\n\nDescription:\n\u56de\u5831\nFailed"));
        check(FeedbackPolicy.metadata(null).equals("unknown"));
        check(FeedbackPolicy.metadata("192.168.1.1").equals("unknown"));
        check(FeedbackPolicy.metadata("fe80::1234").equals("unknown"));
        check(FeedbackPolicy.metadata("name@example.com").equals("unknown"));
        check(FeedbackPolicy.metadata("123456789012345").equals("unknown"));
        check(FeedbackPolicy.metadata("12345678-abcd-1234-abcd-1234567890ab").equals("unknown"));
        check(FeedbackPolicy.metadata("line\nsecret").equals("unknown"));
        check(FeedbackPolicy.metadata("Pixel 9 Pro (XL)").equals("Pixel 9 Pro (XL)"));
        check(FeedbackPolicy.cleanDescription("\u0000\u202eabc\r\nx\u0007").equals("abc\nx"));
        check(FeedbackPolicy.cleanDescription("\uD800abc\uDC00").equals("abc"));
        check(FeedbackPolicy.cleanDescription(null).isEmpty());
        boolean rejected = false;
        try { FeedbackPolicy.report("1", 1, "8", 26, null, null, null, "\u0000 \n"); }
        catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected);
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 1499; i++) many.append('x');
        many.appendCodePoint(0x1f600).append('z');
        check(FeedbackPolicy.cleanDescription(many.toString()).length() == 1499);
        many.setLength(0);
        for (int i = 0; i < 10000; i++) many.append('x');
        check(FeedbackPolicy.cleanDescription(many.toString()).length() == 1500);
        check(FeedbackPolicy.report("1", 1, "8", 26, null, null, null, "test").contains("Summary: GENERAL"));
        check(FeedbackPolicy.ISSUE_URL.equals("https://github.com/often591-create/Modify/issues/new"));
        System.out.println("FeedbackPolicyTest: " + checks + " checks passed");
    }
}
