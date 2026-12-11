package com.often591.modify;

public class InstallerResultTest {
    private static void check(boolean expected, String output) {
        if (InstallResult.confirmed(output) != expected)
            throw new AssertionError("Unexpected result: " + output);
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
        System.out.println("Installer result tests passed");
    }
}
