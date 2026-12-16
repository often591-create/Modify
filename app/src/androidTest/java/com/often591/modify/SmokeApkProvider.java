package com.often591.modify;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

/** Test-APK-only fixture. It exposes its own APK at two fixed read-only content URIs. */
public final class SmokeApkProvider extends ContentProvider {
    static final Uri APK = Uri.parse("content://com.often591.modify.smokeprovider/fixture.apk");
    static final Uri COPY=Uri.parse("content://com.often591.modify.smokeprovider/copy.apk");
    @Override public boolean onCreate() { return true; }
    private File apk(Uri uri) throws FileNotFoundException {
        if ((!APK.equals(uri) && !COPY.equals(uri)) || getContext() == null) throw new FileNotFoundException("Unknown test fixture");
        File file = new File(getContext().getApplicationInfo().sourceDir);
        if (!file.isFile()) throw new FileNotFoundException("Instrumentation APK is unavailable");
        return file;
    }
    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Read-only test fixture");
        return ParcelFileDescriptor.open(apk(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public String getType(Uri uri) {
        if (!APK.equals(uri) && !COPY.equals(uri)) throw new IllegalArgumentException("Unknown test fixture");
        return "application/vnd.android.package-archive";
    }
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sortOrder) {
        try {
            File file=apk(uri);
            String[] columns=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;
            MatrixCursor cursor=new MatrixCursor(columns,1);Object[] values=new Object[columns.length];
            for(int i=0;i<columns.length;i++){
                if(OpenableColumns.DISPLAY_NAME.equals(columns[i]))values[i]=COPY.equals(uri)?"copy.apk":"fixture.apk";
                else if(OpenableColumns.SIZE.equals(columns[i]))values[i]=file.length();
            }
            cursor.addRow(values);return cursor;
        }catch(FileNotFoundException e){throw new IllegalArgumentException(e);}
    }
    @Override public Uri insert(Uri uri,ContentValues values){throw new UnsupportedOperationException("Read-only fixture");}
    @Override public int update(Uri uri,ContentValues values,String selection,String[] args){throw new UnsupportedOperationException("Read-only fixture");}
    @Override public int delete(Uri uri,String selection,String[] args){throw new UnsupportedOperationException("Read-only fixture");}
}
