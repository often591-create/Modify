package com.often591.modify;

public class InstallerResultTest {
    private static int checks;
    private static void check(boolean expected, String output) {
        if (InstallResult.confirmed(output) != expected)
            throw new AssertionError("Unexpected result: " + output);
        checks++;
    }
    private static void session(int expected, String wire) {
        if (InstallSessionPolicy.sessionId(wire) != expected)
            throw new AssertionError("Unexpected session result: " + wire);
        checks++;
    }
    public static void main(String[] args) {
        check(true, "Success");
        check(true, "厂商提示\r\nSuccess\r\n");
        check(false, "");
        check(false, null);
        check(false, "Failure [INSTALL_FAILED_USER_RESTRICTED]");
        check(false, "Error: no package\nSuccess");
        check(false, "Success\nFailure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]");
        check(false, "Success\njava.lang.SecurityException: denied");
        check(false, "Success\nINSTALL_FAILED_MISSING_SPLIT");
        if (!InstallResult.hint("INSTALL_FAILED_UPDATE_INCOMPATIBLE").contains("签名"))
            throw new AssertionError("Missing signing diagnostic");
        if (!InstallResult.hint("INSTALL_FAILED_USER_RESTRICTED").contains("厂商"))
            throw new AssertionError("Missing OEM diagnostic");
        checks += 2; // diagnostic assertions above
        String valid = "0\nSuccess: created install session [123]\n";
        session(123, valid);
        session(-1, "-1\nSuccess: created install session [123]");
        session(-1, valid + "Success: created install session [124]");
        session(-1, valid + "Success: created install session [9999999999]");
        session(-1, "0\nSuccess: created install session [2147483648]");
        for (String marker : new String[]{BoundedCommandOutput.HEAD_MARKER, BoundedCommandOutput.TAIL_MARKER}) {
            check(false, "Success\n" + marker);
            session(-1, valid + marker);
            if (!InstallResult.reason("Success\n" + marker).contains("结果待核对"))
                throw new AssertionError("Missing incomplete-output diagnostic");
            if (!InstallResult.hint("Success\n" + marker).contains("是否已安装"))
                throw new AssertionError("Missing manual verification hint");
            checks += 2;
        }
        check(false, "Success\rPermission Denial: denied");
        check(false, "Success\nFailed: denied");
        session(-1, valid + "error: denied");
        session(-1, valid + "java.lang.SecurityException: denied");
        session(-1, valid + "Permission Denial: denied");
        session(-1, valid + "Failed: denied");
        String prefix = "Success\n";
        BoundedCommandOutput bounded = new BoundedCommandOutput(prefix.length(), new String[]{"pm", "install"});
        byte[] bytes = (prefix + "Failure [INSTALL_FAILED_ABORTED]").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        bounded.append(bytes, 0, bytes.length);
        check(false, bounded.text());
        // Long output retains the uncertainty diagnostic even when display text is shortened.
        StringBuilder longOutput = new StringBuilder("Success\n");
        for (int i = 0; i < 2000; i++) longOutput.append('x');
        longOutput.append(BoundedCommandOutput.HEAD_MARKER);
        if (!InstallResult.reason(longOutput.toString()).contains("结果待核对"))
            throw new AssertionError("Truncation marker outside display prefix was missed");
        checks++;
        System.out.println("InstallerResult: " + checks + " regression checks passed");
    }
}
