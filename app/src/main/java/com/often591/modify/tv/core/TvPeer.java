package com.often591.modify.tv.core;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PublicKey;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import javax.net.ssl.X509TrustManager;

/** The TV has a local certificate. Pairing authenticates its RSA key with the on-screen code. */
public final class TvPeer implements X509TrustManager {
    private static final String PREFIX = "tv-key-sha256:";
    private final String expected;

    private TvPeer(String expected) { this.expected = expected; }

    public static TvPeer forConnection(int port, String pin) throws CertificateException {
        if (port == 6467 && pin == null) return new TvPeer(null);
        if (port != 6466 || !paired(pin)) throw new CertificateException("請重新配對電視");
        return new TvPeer(pin);
    }

    public static boolean paired(String pin) {
        return pin != null && pin.startsWith(PREFIX)
                && pin.substring(PREFIX.length()).matches("[A-Za-z0-9+/]{43}=");
    }

    public static String fingerprint(PublicKey key) {
        try {
            byte[] sha = MessageDigest.getInstance("SHA-256").digest(key.getEncoded());
            return PREFIX + Base64.getEncoder().encodeToString(sha);
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    void verify(PublicKey key) throws CertificateException {
        if (!(key instanceof RSAPublicKey)) throw new CertificateException("不支援此電視的金鑰");
        if (expected != null && !expected.equals(fingerprint(key)))
            throw new CertificateException("電視身分已變更，請確認裝置後重新配對");
    }

    @Override public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
        if (chain == null || chain.length == 0 || chain[0] == null) throw new CertificateException("缺少電視憑證");
        verify(chain[0].getPublicKey());
    }
    @Override public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
        throw new CertificateException("Client connections are not supported");
    }
    @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
}
