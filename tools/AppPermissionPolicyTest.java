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
        AppPermissionPolicy.State a=new AppPermissionPolicy.State(false,"USER_SET|USER_FIXED");
        check(a.same(new AppPermissionPolicy.State(false,"USER_FIXED, USER_SET")), "order independent flag comparison");
        check(!a.same(new AppPermissionPolicy.State(true,"USER_SET|USER_FIXED")), "grant changed");
        check(!a.same(new AppPermissionPolicy.State(false,"USER_SET")), "flags changed");
        check(new AppPermissionPolicy.State(true,"GRANTED_BY_ROLE").blockedReason()!=null, "role grant protected");
        check(new AppPermissionPolicy.State(true,"GRANTED_BY_DEFAULT").blockedReason()!=null, "default grant protected");
        rejects(PREFIX + "        android.permission.CAMERA: granted=true, flags=[ ]\n        android.permission.CAMERA: granted=false, flags=[ ]\n");
        rejects(PREFIX.replace("User 0:", "User 10:") + "        android.permission.CAMERA: granted=true, flags=[ ]\n");
        rejects(PREFIX.replace("[com.example.test]", "[com.example.other]") + "        android.permission.CAMERA: granted=true, flags=[ ]\n");
        rejects(PREFIX + "        android.permission.CAMERA: granted=true, flags=[ ]\n[输出已截断]");
        rejects(PREFIX + "      install permissions:\n        android.permission.CAMERA: granted=true, flags=[ ]\n");
        rejects(PREFIX + "        android.permission.CAMERA: granted=true, flags=0xffff\n");
        String row = "        android.permission.CAMERA: granted=true, flags=[ USER_SET ]\n";
        rejects(PREFIX + row + "        android.permission.CAMERA: granted=unknown, flags=[ ]\n");
        rejects(PREFIX + "        android.permission.CAMERA: granted=unknown, flags=[ ]\n" + row);
        rejects(PREFIX + row + "        android.permission.CAMERA flags=0xffff\n");
        rejects(PREFIX + row + "        android.permission.CAMERA\n");
        rejects(PREFIX + row + "        android.permission.CAMERA: granted=false, flags=0xffff\n");
        rejects(PREFIX + row + "Error: package dump incomplete\n");
        rejects(PREFIX + row + "java.lang.SecurityException: denied\n");
        rejects(PREFIX + row + "Permission Denial: incomplete dump\n");
        rejects(PREFIX + row + "[日志已截断，仅保留最新部分]\n");
        rejects(PREFIX + row + PREFIX + "        android.permission.CAMERA: granted=unknown, flags=[ ]\n");
        rejects(PREFIX + row + "    User 0: installed=true\n      runtime permissions:\n        android.permission.CAMERA: granted=unknown, flags=[ ]\n");
        rejects(PREFIX + row + "      runtime permissions:\n        android.permission.CAMERA: granted=unknown, flags=[ ]\n");
        check(AppPermissionPolicy.parse(PREFIX + row + "        android.permission.CAMERA_EXTRA: granted=unknown, flags=[ ]\n", PKG, PERMISSION).granted, "exact target only");
        check(AppPermissionPolicy.parse(PREFIX + row + "    User 10: installed=true\n      runtime permissions:\n        android.permission.CAMERA: granted=false, flags=[ ]\n", PKG, PERMISSION).granted, "other user ignored");
        check(AppPermissionPolicy.parse((PREFIX + row).replace("\n", "\r\n"), PKG, PERMISSION).granted, "CRLF output");
        check(AppPermissionPolicy.parse((PREFIX + row).replace("\n", "\r"), PKG, PERMISSION).granted, "CR output");
        check(AppPermissionPolicy.parse(PREFIX + row + "  Package [com.other] (abc):\n    User 0: installed=true\n      runtime permissions:\n        android.permission.CAMERA: granted=false, flags=[ ]\n", PKG, PERMISSION).granted, "other package ignored");
        System.out.println("AppPermissionPolicy: 27 regression checks passed");
    }
}

