package com.often591.modify;

public final class AppCommandPolicyTest {
    private static int checks;
    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
        checks++;
    }
    private static void rejects(String value) {
        try { AppCommandPolicy.backgroundMode(value); }
        catch (IllegalArgumentException expected) { checks++; return; }
        throw new AssertionError("accepted ambiguous appops output: " + value);
    }
    public static void main(String[] args) {
        check("default".equals(AppCommandPolicy.backgroundMode("No operations.")), "unset mode");
        // v1.0.3: the two-line reply Android 9+ prints for an app that was never changed.
        check("allow".equals(AppCommandPolicy.backgroundMode("No operations.\nDefault mode: allow\n")), "unset mode with default");
        check("allow".equals(AppCommandPolicy.backgroundMode("No operations.\r\nDefault mode: allow")), "CRLF default");
        try { AppCommandPolicy.backgroundMode("No operations.\nDefault mode: unknown"); throw new AssertionError("unknown default accepted"); }
        catch (IllegalArgumentException expected) { checks++; }
        check("ignore".equals(AppCommandPolicy.backgroundMode("  RUN_ANY_IN_BACKGROUND: ignore; time=+1m2s ago")), "OEM timing suffix");
        check("foreground".equals(AppCommandPolicy.backgroundMode("RUN_ANY_IN_BACKGROUND: foreground\n")), "foreground");
        rejects(""); rejects("RUN_ANY_IN_BACKGROUND: unknown");
        rejects("RUN_ANY_IN_BACKGROUND: allow\nRUN_ANY_IN_BACKGROUND: deny");
        rejects("Error: RUN_ANY_IN_BACKGROUND: allow");
        check(AppCommandPolicy.supportsCacheOnly("  clear [--user USER_ID] [--cache-only] PACKAGE\n    Deletes data."), "cache support");
        check(!AppCommandPolicy.supportsCacheOnly("clear [--user USER_ID] PACKAGE"), "must not clear data");
        check(!AppCommandPolicy.supportsCacheOnly("some other command --cache-only"), "capability context");
        check(!AppCommandPolicy.supportsCacheOnly("clear [--cache-only] PACKAGE\n[输出已截断]"), "truncated help");
        check(AppCommandPolicy.success("Success\n"), "success");
        check(!AppCommandPolicy.success("Success\nFailure [DENIED]"), "mixed failure");
        check(!AppCommandPolicy.success("not Success"), "substring success");
        check(AppCommandPolicy.validPermission("android.permission.CAMERA"), "permission");
        check(!AppCommandPolicy.validPermission("android.permission.CAMERA;reboot"), "injection permission");
        check(!AppCommandPolicy.validPermission(""), "empty permission");
        check(AppCommandPolicy.permissionFailure("SecurityException: Permission is policy fixed").contains("固定"), "fixed diagnosis");
        // PackageManager states: 0 default, 1 enabled, 2 disabled, 3 disabled-user, 4 disabled-until-used.
        check(AppCommandPolicy.canSwitchEnabledState(false, 1, 3), "shell disable-user");
        check(AppCommandPolicy.canSwitchEnabledState(false, 3, 1), "shell re-enable");
        check(AppCommandPolicy.canSwitchEnabledState(false, 0, 3), "shell default to disable-user");
        check(!AppCommandPolicy.canSwitchEnabledState(false, 4, 1), "shell cannot enable disabled-until-used");
        check(!AppCommandPolicy.canSwitchEnabledState(false, 2, 1), "shell cannot enable system-disabled");
        check(!AppCommandPolicy.canSwitchEnabledState(false, 0, 4), "shell cannot restore disabled-until-used");
        check(!AppCommandPolicy.canSwitchEnabledState(false, 0, 2), "shell cannot restore disabled");
        check(AppCommandPolicy.canSwitchEnabledState(true, 4, 1), "root may change any state");
        // A real bounded output may contain a valid-looking prefix but hide a conflicting suffix.
        for (String marker : new String[]{BoundedCommandOutput.HEAD_MARKER, BoundedCommandOutput.TAIL_MARKER}) {
            rejects("RUN_ANY_IN_BACKGROUND: allow\n" + marker);
            rejects("No operations.\nDefault mode: allow\n" + marker);
            check(!AppCommandPolicy.success("Success\n" + marker), "incomplete confirmation");
            check(!AppCommandPolicy.supportsCacheOnly("clear [--cache-only] PACKAGE\n" + marker), "incomplete help");
        }
        rejects("RUN_ANY_IN_BACKGROUND: allow\nError: permission denied");
        rejects("Failure: denied\nRUN_ANY_IN_BACKGROUND: ignore");
        rejects("RUN_ANY_IN_BACKGROUND: allow\njava.lang.SecurityException: denied");
        rejects("RUN_ANY_IN_BACKGROUND: allow\nPermission Denial: denied");
        rejects("No operations.\nRUN_ANY_IN_BACKGROUND: allow");
        rejects("Default mode: deny\nRUN_ANY_IN_BACKGROUND: allow");
        rejects("RUN_ANY_IN_BACKGROUND: allow\nRUN_ANY_IN_BACKGROUND: unknown");
        rejects("Uid mode: RUN_ANY_IN_BACKGROUND: deny\nRUN_ANY_IN_BACKGROUND: allow");
        rejects("RUN_ANY_IN_BACKGROUND: allow\r\nFailed: denied");
        rejects("RUN_ANY_IN_BACKGROUND: allow\rPermission Denial: denied");
        rejects("RUN_ANY_IN_BACKGROUND: allow; RUN_ANY_IN_BACKGROUND: deny");
        rejects("RUN_ANY_IN_BACKGROUND:\nallow");
        check(!AppCommandPolicy.supportsCacheOnly("clear\n[--cache-only] PACKAGE"), "split help declaration");
        check(AppCommandPolicy.supportsCacheOnly("\tclear [--cache-only] PACKAGE\r\n"), "valid CRLF help");
        check("allow".equals(AppCommandPolicy.backgroundMode("Package mode:\n  RUN_ANY_IN_BACKGROUND: allow; time=+1s")), "recognized package mode");
        String prefix = "RUN_ANY_IN_BACKGROUND: allow\n";
        BoundedCommandOutput bounded = new BoundedCommandOutput(prefix.length(), new String[]{"cmd", "appops"});
        byte[] payload = (prefix + "RUN_ANY_IN_BACKGROUND: deny\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        bounded.append(payload, 0, payload.length);
        check(bounded.text().contains(BoundedCommandOutput.HEAD_MARKER), "test must actually truncate output");
        rejects(bounded.text());
        BoundedCommandOutput complete = new BoundedCommandOutput(prefix.length(), new String[]{"cmd", "appops"});
        byte[] exact = prefix.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        complete.append(exact, 0, exact.length);
        check("allow".equals(AppCommandPolicy.backgroundMode(complete.text())), "exact capacity is not truncation");
        System.out.println("AppCommandPolicy: " + checks + " regression checks passed");
    }
}
