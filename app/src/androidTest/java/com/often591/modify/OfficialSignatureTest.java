package com.often591.modify;

import android.content.Context;
import android.content.pm.Signature;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class OfficialSignatureTest {
    @Test public void officialBuildAcceptedAndInvalidSignerSetsRejected() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(OfficialSignature.trusted(context));
        assertFalse(OfficialSignature.trusted(null));
        assertFalse(OfficialSignature.matches(null));
        assertFalse(OfficialSignature.matches(new Signature[0]));
        assertFalse(OfficialSignature.matches(new Signature[]{null}));
        Signature wrong = new Signature(new byte[]{1, 2, 3});
        assertFalse(OfficialSignature.matches(new Signature[]{wrong}));
        assertFalse(OfficialSignature.matches(new Signature[]{wrong, wrong}));
    }
}
