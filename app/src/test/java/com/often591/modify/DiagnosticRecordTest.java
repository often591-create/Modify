package com.often591.modify;

import org.junit.Test;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class DiagnosticRecordTest {
    private DiagnosticRecord record() {
        DiagnosticRecord r = new DiagnosticRecord("com.example", 10020, 101, 203, "cert");
        r.componentsComplete = r.opsComplete = true;
        return r;
    }

    @Test public void roundTripAndTampering() throws Exception {
        DiagnosticRecord a = record();
        a.add("Permission/CAMERA", "granted");
        a.add("Component/Service/測試", "enabled");
        byte[] data = a.encode();
        DiagnosticRecord b = DiagnosticRecord.decode(data);
        assertTrue(a.matches(b));
        assertEquals(a.values, b.values);
        assertArrayEquals(data, b.encode());
        for (int i : new int[]{0, 4, data.length-1}) {
            byte[] bad = data.clone();
            bad[i] ^= 1;
            assertThrows(IOException.class, () -> DiagnosticRecord.decode(bad));
        }
        assertThrows(IOException.class, () -> DiagnosticRecord.decode(Arrays.copyOf(data, 7)));
        assertThrows(IOException.class, () -> DiagnosticRecord.decode(new byte[DiagnosticRecord.LIMIT+1]));
    }

    @Test public void blockReinstallOrUnverifiableOwner() {
        DiagnosticRecord now = record();
        for (DiagnosticRecord old : Arrays.asList(
                new DiagnosticRecord("com.other",10020,101,203,"cert"),
                new DiagnosticRecord("com.example",10021,101,203,"cert"),
                new DiagnosticRecord("com.example",10020,102,203,"cert"),
                new DiagnosticRecord("com.example",10020,101,203,"other"),
                new DiagnosticRecord("com.example",10020,101,203,""))) {
            assertFalse(now.matches(old));
            assertThrows(IllegalArgumentException.class, () -> now.compare(old));
        }
    }

    @Test public void changesAndUnknownsAreDisjoint() {
        DiagnosticRecord old = record(), now = record();
        old.add("AppOps/UID/CAMERA","allow");
        now.add("AppOps/package/CAMERA","allow");
        old.add("Component/Receiver/A","enabled");
        old.add("Permission/CAMERA","granted");
        now.add("Permission/CAMERA","denied");
        now.add("Permission/READ_SMS","?");
        List<DiagnosticRecord.Line> full = now.compare(old);
        assertEquals(5, full.size());
        assertEquals(4, full.stream().filter(DiagnosticRecord.Line::changed).count());
        now.opsComplete = now.componentsComplete = false;
        List<DiagnosticRecord.Line> partial = now.compare(old);
        assertEquals(1, partial.stream().filter(DiagnosticRecord.Line::changed).count());
        assertEquals(4, partial.stream().filter(x -> x.uncertain).count());
        assertEquals(0, now.compare(null).stream().filter(DiagnosticRecord.Line::changed).count());
        assertThrows(IllegalArgumentException.class, () -> now.add("Permission/CAMERA","denied"));
    }
}
