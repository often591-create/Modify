package com.often591.modify;

import java.io.File;
import java.io.IOException;

/** Pure path policy shared by URI creation and the read-only APK provider. */
final class ApkSharePath {
    private ApkSharePath() {}
    static boolean valid(String path) {
        return path != null && path.matches("/[0-9a-f]{32}/(?:source|entry)-[0-9]{1,6}\\.apk");
    }
    static File resolve(File cache,String path) throws IOException {
        if (cache == null || !valid(path)) throw new IOException("无效的 APK 共享路径");
        File base = new File(cache.getCanonicalFile(),"installer");
        File file = new File(base,path.substring(1));
        if (!file.getCanonicalFile().equals(file.getAbsoluteFile()))
            throw new IOException("APK 共享路径不能包含符号链接");
        return file;
    }
    static String relative(File cache,File file) throws IOException {
        if (cache == null || file == null) throw new IOException("APK 文件不存在");
        File base = new File(cache.getCanonicalFile(),"installer");
        File absolute = file.getAbsoluteFile();
        if (!absolute.equals(absolute.getCanonicalFile())) throw new IOException("APK 不能通过符号链接共享");
        String prefix = base.getAbsolutePath()+File.separator, full = absolute.getAbsolutePath();
        if (!full.startsWith(prefix)) throw new IOException("APK 不在本次安装缓存目录内");
        String path = "/"+full.substring(prefix.length()).replace(File.separatorChar,'/');
        if (!valid(path) || !resolve(cache,path).equals(absolute)) throw new IOException("APK 缓存路径格式不受支持");
        return path;
    }
}
