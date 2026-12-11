package com.often591.modify;

public final class AppPermissionPolicyTest {
    private static final String PKG = "com.example.test", PERMISSION = "android.permission.CAMERA";
    private static final String PREFIX = "Packages:\n  Package [com.example.test] (deadbeef):\n    requested permissions:\n      android.permission.CAMERA\n    User 0: installed=true\n      runtime permissions:\n";
    private static void check(boolean ok, String msg) { if (!ok) throw new AssertionError(msg); }
    private static void rejects(String text) {
        try { AppPermissionPolicy.parse(text, PKG, PERMISSION); }
        catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("accepted ambiguous permission state");
    }
    public static void main(String[] args) {
        AppPermissionPolicy.State state = AppPermissionPolicy.parse(PREFIX + "        android.permission.CAMERA: granted=false, flags=[ USER_SET|USER_FIXED ]\n", PKG, PERMISSION);
        check(!state.granted && state.blockedReason() == null, "ordinary grant state");
        check(AppPermissionPolicy.parse(PREFIX + "        android.permission.CAMERA: granted=true, flags=[ SYSTEM_FIXED ]\n", PKG, PERMISSION).blockedReason() != null, "fixed protection");
        check(AppPermissionPolicy.parse(PREFIX + "        android.permission.CAMERA: granted=true, flags=[ ONE_TIME ]\n", PKG, PERMISSION).blockedReason() != null, "one-time state");
        check(AppPermissionPolicy.parse(PREFIX + "        android.permission.CAMERA: granted=true, flags=[ OEM_FLAG ]\n", PKG, PERMISSION).blockedReason() != null, "unknown OEM flags");
        rejects(PREFIX + "        android.permission.CAMERA: granted=true, flags=[ ]\n        android.permission.CAMERA: granted=false, flags=[ ]\n");
        rejects(PREFIX.replace("User 0:", "User 10:") + "        android.permission.CAMERA: granted=true, flags=[ ]\n");
        rejects(PREFIX.replace("[com.example.test]", "[com.example.other]") + "        android.permission.CAMERA: granted=true, flags=[ ]\n");
        rejects(PREFIX + "        android.permission.CAMERA: granted=true, flags=[ ]\n[输出已截断]");
        rejects(PREFIX + "      install permissions:\n        android.permission.CAMERA: granted=true, flags=[ ]\n");
        rejects(PREFIX + "        android.permission.CAMERA: granted=true, flags=0xffff\n");
        System.out.println("AppPermissionPolicy: 10 regression checks passed");
    }
}
