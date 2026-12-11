package com.often591.modify;

public final class AppCommandPolicyTest {
    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
    }
    private static void rejects(String value) {
        try { AppCommandPolicy.backgroundMode(value); }
        catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("accepted ambiguous appops output: " + value);
    }
    public static void main(String[] args) {
        check("default".equals(AppCommandPolicy.backgroundMode("No operations.")), "unset mode");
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
        System.out.println("AppCommandPolicy: 18 regression checks passed");
    }
}
