package com.often591.modify;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** Atomic no-clobber rename only. No Java/non-atomic fallback is permitted. */
final class NativeFiles {
    private static final String PREFIX = "/proc/self/fd/";
    private static volatile boolean loaded;
    private static volatile String loadFailure = "原子文件操作库尚未初始化";
    private NativeFiles() {}

    static synchronized void init(Context context) {
        if (loaded) return;
        try {
            if (context == null || context.getApplicationInfo() == null
                    || context.getApplicationInfo().nativeLibraryDir == null)
                throw new IllegalStateException("没有可用的应用原生库目录");
            File library = new File(context.getApplicationInfo().nativeLibraryDir, "libmodify_fs.so");
            if (!library.isFile()) throw new IllegalStateException("当前架构未提供原子文件操作库");
            System.load(library.getAbsolutePath());
            loaded = true; loadFailure = "";
        } catch (LinkageError | RuntimeException e) {
            loaded = false;
            String detail = e.getMessage();
            loadFailure = detail == null ? e.getClass().getSimpleName() : detail;
            if (loadFailure.length() > 500) loadFailure = loadFailure.substring(0, 500);
        }
    }

    static void renameNoReplace(String source, String destination) throws IOException {
        byte[] from = anchored(source), to = anchored(destination);
        if (!loaded) throw new IOException("当前设备无法安全执行不覆盖的重命名：" + loadFailure);
        try { renameNative(from, to); }
        catch (LinkageError e) {
            loaded = false; loadFailure = "原子文件操作库与当前版本不兼容";
            throw new IOException(loadFailure + "，未使用可能覆盖文件的替代操作", e);
        }
    }

    private static byte[] anchored(String path) throws IOException {
        if (path == null || !path.startsWith(PREFIX)) throw new IOException("原子重命名只接受已打开目录的句柄路径");
        int slash = path.indexOf('/', PREFIX.length());
        if (slash < 0) throw new IOException("目录句柄路径缺少文件名");
        String descriptor = path.substring(PREFIX.length(), slash);
        if (!descriptor.matches("[0-9]{1,10}")) throw new IOException("无效目录句柄");
        try { if (Long.parseLong(descriptor) > Integer.MAX_VALUE) throw new NumberFormatException(); }
        catch (NumberFormatException e) { throw new IOException("目录句柄超出范围", e); }
        String name = path.substring(slash + 1);
        if (!FilePolicy.validName(name)) throw new IOException("原子重命名的文件名无效");
        try {
            ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(path));
            byte[] bytes = new byte[encoded.remaining()]; encoded.get(bytes); return bytes;
        } catch (CharacterCodingException e) { throw new IOException("文件名不是有效 Unicode，已阻止重命名", e); }
    }
    private static native void renameNative(byte[] source, byte[] destination) throws IOException;
}
