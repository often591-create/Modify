package com.often591.modify;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import java.security.MessageDigest;

/** Offline, fail-closed check of the current installed APK signer, not signer history. */
final class OfficialSignature {
    static final String PACKAGE = "com.often591.modify";
    static final String SHA256 = "6915564d906ef4e4e0391acf724655245c8ef5549dcd5599e15cdcf5d8107428";
    static final String DENIED = "Modify: official signing certificate required";
    private OfficialSignature() {}

    @SuppressWarnings("deprecation")
    static boolean trusted(Context context) {
        if (context == null) return false;
        try {
            PackageManager pm = context.getPackageManager();
            Signature[] signers;
            if (Build.VERSION.SDK_INT >= 28) {
                PackageInfo info = pm.getPackageInfo(PACKAGE, PackageManager.GET_SIGNING_CERTIFICATES);
                if (info.signingInfo == null || info.signingInfo.hasMultipleSigners()) return false;
                signers = info.signingInfo.getApkContentsSigners();
            } else {
                signers = pm.getPackageInfo(PACKAGE, PackageManager.GET_SIGNATURES).signatures;
            }
            return matches(signers);
        } catch (Exception e) {
            return false;
        }
    }

    static boolean matches(Signature[] signers) {
        if (signers == null || signers.length != 1 || signers[0] == null) return false;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(signers[0].toByteArray());
            byte[] expected = new byte[32];
            for (int i = 0; i < expected.length; i++)
                expected[i] = (byte) Integer.parseInt(SHA256.substring(i * 2, i * 2 + 2), 16);
            return MessageDigest.isEqual(expected, digest);
        } catch (Exception e) {
            return false;
        }
    }

    static void require(Context context) {
        if (!trusted(context)) throw new SecurityException(DENIED);
    }
}
