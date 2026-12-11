package com.often591.modify;

import android.content.Context;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** Owned descriptors with atomic CLOEXEC plus atomic no-clobber rename. */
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

    static ParcelFileDescriptor openStorageRoot() throws IOException {
        return openOwned("/storage/emulated/0", 0);
    }

    /** The trusted root comes from this process's Android Context, never a caller-supplied path. */
    static ParcelFileDescriptor openCacheRoot(Context context) throws IOException {
        if (context == null || context.getCacheDir() == null) throw new IOException("应用缓存目录不可用");
        return openOwned(context.getCacheDir().getCanonicalPath(), 1);
    }

    static ParcelFileDescriptor openDirectoryChild(String path) throws IOException { return openOwned(path, 2); }
    static ParcelFileDescriptor openReadOnly(String path) throws IOException { return openOwned(path, 3); }
    static ParcelFileDescriptor createExclusive(String path) throws IOException { return openOwned(path, 4); }

    private static ParcelFileDescriptor openOwned(String path, int kind) throws IOException {
        if (!loaded) throw new IOException("无法安全打开文件描述符：" + loadFailure);
        byte[] encoded = kind >= 2 ? anchored(path) : utf8(path, 4096);
        try {
            ParcelFileDescriptor result = openOwnedNative(encoded, kind);
            if (result == null) throw new IOException("原生文件打开没有返回有效句柄");
            return result;
        } catch (LinkageError e) {
            loaded = false; loadFailure = "文件描述符安全库与当前版本不兼容";
            throw new IOException(loadFailure, e);
        }
    }

    /** Android's public Java O_CLOEXEC constant starts at API 27; NDK supplies the ABI value on 26. */
    static int closeOnExecFlag() throws IOException {
        if (!loaded) throw new IOException("无法安全打开文件描述符：" + loadFailure);
        try {
            int flag = closeOnExecFlagNative();
            if (flag <= 0) throw new IOException("原生库未返回有效的 close-on-exec 旗标");
            return flag;
        } catch (LinkageError e) {
            loaded = false; loadFailure = "文件描述符安全库与当前版本不兼容";
            throw new IOException(loadFailure, e);
        }
    }

    /** Read-only check; deliberately does not expose flag mutation or arbitrary fcntl. */
    static boolean isCloseOnExec(int descriptor) throws IOException {
        if (descriptor < 0) throw new IOException("无效文件描述符");
        if (!loaded) throw new IOException("无法核实文件描述符：" + loadFailure);
        try { return isCloseOnExecNative(descriptor); }
        catch (LinkageError e) {
            loaded = false; loadFailure = "文件描述符安全库与当前版本不兼容";
            throw new IOException(loadFailure, e);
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
        return utf8(path, 4096);
    }

    private static byte[] utf8(String path, int limit) throws IOException {
        if (path == null || path.indexOf('\0') >= 0 || path.length() > limit)
            throw new IOException("文件路径为空、含无效字符或过长");
        try {
            ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(path));
            if (encoded.remaining() > limit) throw new IOException("文件路径编码过长");
            byte[] bytes = new byte[encoded.remaining()]; encoded.get(bytes); return bytes;
        } catch (CharacterCodingException e) { throw new IOException("文件名不是有效 Unicode，已停止文件操作", e); }
    }
    private static native void renameNative(byte[] source, byte[] destination) throws IOException;
    private static native int closeOnExecFlagNative();
    private static native boolean isCloseOnExecNative(int descriptor) throws IOException;
    private static native ParcelFileDescriptor openOwnedNative(byte[] path, int kind) throws IOException;
}
