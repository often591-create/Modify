package com.often591.modify;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/** Exact file grants only. Never exposes a directory, writable descriptor, or arbitrary cache data. */
public class ApkShareProvider extends ContentProvider {
    static final String MIME = "application/vnd.android.package-archive";
    static String authority(Context context) { return context.getPackageName()+".apkshare"; }

    @Override public void attachInfo(Context context,ProviderInfo info) {
        if (info == null || info.exported || !info.grantUriPermissions || !authority(context).equals(info.authority))
            throw new SecurityException("APK 共享提供方配置不安全");
        super.attachInfo(context,info);
    }
    @Override public boolean onCreate() { return getContext() != null; }

    static Uri uri(Context context,File apk) throws IOException {
        String path = ApkSharePath.relative(context.getCacheDir(),apk);
        checkedFile(context,path);
        return new Uri.Builder().scheme("content").authority(authority(context)).encodedPath(path).build();
    }

    private static File checkedFile(Context context,String path) throws IOException {
        File file = ApkSharePath.resolve(context.getCacheDir(),path);
        try {
            StructStat stat = Os.lstat(file.getAbsolutePath());
            if (!OsConstants.S_ISREG(stat.st_mode) || stat.st_size <= 0 || stat.st_size > ArchivePolicy.MAX_APK)
                throw new IOException("APK 文件类型或大小无效");
        } catch (android.system.ErrnoException e) { throw new IOException("APK 文件已失效，请重新选择",e); }
        return file;
    }

    private File checkedUri(Uri uri) throws IOException {
        Context context = getContext();
        if (context == null || uri == null || !"content".equals(uri.getScheme()) || !authority(context).equals(uri.getAuthority())
                || uri.getQuery() != null || uri.getFragment() != null || !ApkSharePath.valid(uri.getEncodedPath()))
            throw new SecurityException("无效的 APK 共享 URI");
        if (Binder.getCallingUid() != android.os.Process.myUid()
                && context.checkUriPermission(uri,Binder.getCallingPid(),Binder.getCallingUid(),Intent.FLAG_GRANT_READ_URI_PERMISSION)
                != PackageManager.PERMISSION_GRANTED) throw new SecurityException("没有此 APK 的临时读取授权");
        return checkedFile(context,uri.getEncodedPath());
    }

    @Override public ParcelFileDescriptor openFile(Uri uri,String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new SecurityException("APK 共享仅允许只读");
        try {
            File file = checkedUri(uri);
            Context context = getContext();
            String relative = ApkSharePath.relative(context.getCacheDir(),file);
            String session = relative.substring(1,relative.lastIndexOf('/'));
            NativeFiles.init(context);
            ParcelFileDescriptor owned = null;
            try {
                try (ParcelFileDescriptor cache = NativeFiles.openCacheRoot(context);
                     ParcelFileDescriptor installer = NativeFiles.openDirectoryChild(anchor(cache,"installer"));
                     ParcelFileDescriptor directory = NativeFiles.openDirectoryChild(anchor(installer,session))) {
                    owned = NativeFiles.openReadOnly(anchor(directory,file.getName()));
                    StructStat stat = Os.fstat(owned.getFileDescriptor());
                    if (!OsConstants.S_ISREG(stat.st_mode) || stat.st_size <= 0 || stat.st_size > ArchivePolicy.MAX_APK)
                        throw new IOException("APK 文件在打开时发生变化");
                }
                ParcelFileDescriptor result = owned; owned = null;
                return result;
            } finally { if (owned != null) owned.close(); }
        } catch (SecurityException e) { throw e; }
        catch (Exception e) {
            FileNotFoundException error = new FileNotFoundException("无法读取 APK："+e.getMessage());
            error.initCause(e); throw error;
        }
    }

    private static String anchor(ParcelFileDescriptor directory,String name) {
        return "/proc/self/fd/"+directory.getFd()+"/"+name;
    }

    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String order) {
        try {
            File file = checkedUri(uri);
            if (selection != null || args != null || order != null) throw new IllegalArgumentException("不支持 APK 查询条件");
            String[] columns = projection == null ? new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE} : projection;
            if (columns.length > 8) throw new IllegalArgumentException("查询列过多");
            Object[] values = new Object[columns.length];
            for (int i=0;i<columns.length;i++) {
                if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) values[i]=file.getName();
                else if (OpenableColumns.SIZE.equals(columns[i])) values[i]=file.length();
                else values[i]=null;
            }
            MatrixCursor cursor = new MatrixCursor(columns,1); cursor.addRow(values); return cursor;
        } catch (IOException e) { throw new IllegalArgumentException("APK 文件已失效",e); }
    }
    @Override public String getType(Uri uri) {
        // Android may resolve a MIME type before it has attached a URI grant to
        // the recipient. This answer is constant and performs no file read/stat.
        Context context=getContext();
        if (context == null || uri == null || !"content".equals(uri.getScheme()) || !authority(context).equals(uri.getAuthority())
                || uri.getQuery() != null || uri.getFragment() != null || !ApkSharePath.valid(uri.getEncodedPath()))
            throw new IllegalArgumentException("无效的 APK 共享 URI");
        return MIME;
    }
    @Override public Uri insert(Uri uri,ContentValues values) { throw new UnsupportedOperationException("只读 APK 提供方"); }
    @Override public int update(Uri uri,ContentValues values,String where,String[] args) { throw new UnsupportedOperationException("只读 APK 提供方"); }
    @Override public int delete(Uri uri,String where,String[] args) { throw new UnsupportedOperationException("只读 APK 提供方"); }
}
