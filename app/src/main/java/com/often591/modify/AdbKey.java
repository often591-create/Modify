package com.often591.modify;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/** The RSA identity this phone presents to adbd. Never leaves the device except the public half. */
final class AdbKey {
    private static final int BITS = 2048;
    private static final int WORDS = BITS / 32;
    // DER prefix of a SHA-1 DigestInfo; adbd verifies the 20-byte token as if it were a SHA-1 hash.
    private static final byte[] SHA1_PREFIX = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};

    private final PrivateKey privateKey;
    private final BigInteger modulus;
    private final BigInteger exponent;
    private final byte[] pkcs8;

    private AdbKey(byte[] pkcs8) throws GeneralSecurityException {
        PrivateKey key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
        if (!(key instanceof RSAPrivateCrtKey)) throw new GeneralSecurityException("Not an RSA CRT key");
        RSAPrivateCrtKey crt = (RSAPrivateCrtKey) key;
        if (crt.getModulus().bitLength() != BITS) throw new GeneralSecurityException("Key must be 2048 bits");
        this.privateKey = key; this.modulus = crt.getModulus(); this.exponent = crt.getPublicExponent(); this.pkcs8 = pkcs8.clone();
    }

    static AdbKey generate() throws GeneralSecurityException {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(BITS);
        KeyPair pair = gen.generateKeyPair();
        return new AdbKey(pair.getPrivate().getEncoded());
    }

    static AdbKey fromPkcs8(byte[] bytes) throws GeneralSecurityException { return new AdbKey(bytes); }

    byte[] pkcs8() { return pkcs8.clone(); }

    /** Signs the 20-byte AUTH token the way adb does (PKCS#1 v1.5, token used as the SHA-1 digest). */
    byte[] sign(byte[] token) throws GeneralSecurityException {
        if (token == null || token.length != 20) throw new GeneralSecurityException("Unexpected AUTH token size");
        byte[] block = new byte[SHA1_PREFIX.length + token.length];
        System.arraycopy(SHA1_PREFIX, 0, block, 0, SHA1_PREFIX.length);
        System.arraycopy(token, 0, block, SHA1_PREFIX.length, token.length);
        Signature s = Signature.getInstance("NONEwithRSA");
        s.initSign(privateKey);
        s.update(block);
        return s.sign();
    }

    /** android_pubkey.c layout, base64, followed by " name" and a NUL, as adbd expects in AUTH type 3. */
    byte[] publicKeyForAuth(String name) {
        String safe = name == null ? "modify" : name.replaceAll("[^A-Za-z0-9@._-]", "_");
        byte[] struct = publicStruct();
        byte[] b64 = Base64.getEncoder().encode(struct);
        byte[] suffix = (" " + safe).getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] out = new byte[b64.length + suffix.length + 1];
        System.arraycopy(b64, 0, out, 0, b64.length);
        System.arraycopy(suffix, 0, out, b64.length, suffix.length);
        return out;
    }

    byte[] publicStruct() {
        ByteBuffer b = ByteBuffer.allocate(4 + 4 + 2 * (BITS / 8) + 4).order(ByteOrder.LITTLE_ENDIAN);
        BigInteger two32 = BigInteger.ONE.shiftLeft(32);
        long n0inv = two32.subtract(modulus.mod(two32).modInverse(two32)).mod(two32).longValue();
        BigInteger rr = BigInteger.ONE.shiftLeft(2 * BITS).mod(modulus);
        b.putInt(WORDS);
        b.putInt((int) n0inv);
        b.put(littleEndian(modulus));
        b.put(littleEndian(rr));
        b.putInt(exponent.intValue());
        return b.array();
    }

    /** Short SHA-256 fingerprint of the public key for display, e.g. "1D:2B:EF:…" (first 8 bytes). */
    String fingerprint() {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(publicStruct());
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) { if (i > 0) sb.append(':'); sb.append(String.format("%02X", h[i] & 0xff)); }
            return sb.toString();
        } catch (GeneralSecurityException e) { return "?"; }
    }

    private static byte[] littleEndian(BigInteger v) {
        byte[] out = new byte[BITS / 8];
        byte[] be = v.toByteArray();
        for (int i = 0; i < be.length && i < out.length + 1; i++) {
            int dest = be.length - 1 - i;
            if (i < out.length) out[i] = be[dest];
        }
        return out;
    }
}
