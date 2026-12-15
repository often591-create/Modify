package com.often591.modify.tv.core;

import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.cert.CertificateException;
import org.junit.Test;
import static org.junit.Assert.*;

public final class TvPeerTest {
    @Test public void legacyOrMissingMarkerNeverAuthorizesARemote() throws Exception {
        for (String pin : new String[]{null, "", "ok", "tv-key-sha256:x"}) {
            assertFalse(TvPeer.paired(pin));
            try { TvPeer.forConnection(6466, pin); fail(); } catch (CertificateException expected) { }
        }
    }

    @Test public void onlyThePairedPublicKeyCanReconnect() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        PublicKey first = gen.generateKeyPair().getPublic();
        PublicKey second = gen.generateKeyPair().getPublic();
        TvPeer pairing = TvPeer.forConnection(6467, null);
        pairing.verify(first);
        String pin = TvPeer.fingerprint(first);
        assertTrue(TvPeer.paired(pin));
        TvPeer remote = TvPeer.forConnection(6466, pin);
        remote.verify(first);
        try { remote.verify(second); fail(); } catch (CertificateException expected) { }
        try { remote.checkServerTrusted(null, "RSA"); fail(); } catch (CertificateException expected) { }
        try { TvPeer.forConnection(6465, null); fail(); } catch (CertificateException expected) { }
    }
}
