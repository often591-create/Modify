package com.often591.modify;

import android.content.Context;
import android.util.Base64;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.zip.CRC32;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Actual compressed RAR streams, in addition to the APK-containing stored RAR tests. */
@RunWith(AndroidJUnit4.class)
public final class ArchiveCompressionTest {
    private static byte[] asset(String name) throws Exception {
        try (InputStream input = InstrumentationRegistry.getInstrumentation().getContext()
                .getAssets().open("archive-fixtures/" + name + ".b64");
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024];
            for (int n; (n = input.read(buffer)) != -1;) output.write(buffer, 0, n);
            return Base64.decode(output.toByteArray(), Base64.DEFAULT);
        }
    }
    private static byte[] decode(String fixture, String entryName, int size) throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File file = File.createTempFile("rar-algorithm-", ".download", context.getCacheDir());
        try {
            byte[] archive = asset(fixture);
            if (fixture.equals("test_read_format_rar3_lowdist_reset.rar")) {
                // The upstream algorithm fixture declares Unix mode 0040: it has
                // no regular-file type. Keep rejecting that original metadata,
                // then supply a typed copy without changing compressed bytes.
                Files.write(file.toPath(), archive);
                try (ArchiveDecoder.Reader reader = new NativeArchiveDecoder().open(file, ArchiveFormat.RAR)) {
                    try { reader.next(); fail("Untyped Unix entry must not bypass the special-file guard"); }
                    catch (java.io.IOException expected) { assertTrue(expected.getMessage().contains("特殊文件")); }
                }
                ByteBuffer metadata = ByteBuffer.wrap(archive).order(ByteOrder.LITTLE_ENDIAN);
                assertEquals(0x74, archive[22] & 255); assertEquals(3, archive[35] & 255);
                assertEquals(0040, metadata.getInt(48));
                metadata.putInt(48, 0100644);
                int headerSize = metadata.getShort(25) & 65535;
                CRC32 headerCrc = new CRC32(); headerCrc.update(archive, 22, headerSize - 2);
                metadata.putShort(20, (short)headerCrc.getValue());
            }
            Files.write(file.toPath(), archive);
            try (ArchiveDecoder.Reader reader = new NativeArchiveDecoder().open(file, ArchiveFormat.detect(file));
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                ArchiveDecoder.Entry entry = reader.next();
                assertNotNull(entry); assertEquals(entryName, entry.name); assertEquals(size, entry.size);
                byte[] buffer = new byte[127];
                for (int n; (n = reader.read(buffer, 0, buffer.length)) != -1;) {
                    assertTrue("Decoder exceeded the known fixture size", n > 0 && output.size() + n <= size);
                    output.write(buffer, 0, n);
                }
                assertEquals(size, output.size()); assertNull(reader.next());
                return output.toByteArray();
            }
        } finally { assertTrue(file.delete()); }
    }
    @Test public void compressedRarAlgorithmsMatchIndependentUpstreamExpectedData() throws Exception {
        byte[] old = decode("test_read_format_rar3_lowdist_reset.rar", "lowdist-reset.bin", 64);
        byte[] expected = new byte[64];
        for (int i = 0; i < 40; i++) expected[i] = (byte)i;
        for (int i = 40; i < 46; i++) expected[i] = (byte)(i - 38);
        for (int i = 46; i < 49; i++) expected[i] = (byte)(i - 33);
        for (int i = 49; i < 64; i++) expected[i] = (byte)(i - 9);
        assertArrayEquals(expected, old);
        byte[] modern = decode("test_read_format_rar5_compressed.rar", "test.bin", 1200);
        ByteBuffer values = ByteBuffer.wrap(modern).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 1; i <= 300; i++) assertEquals(Math.max(0, i * i - 3 * i + 1), values.getInt());
    }
}
