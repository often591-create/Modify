package com.often591.modify;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Test APK only: fixed files, no arbitrary path access. Simulates a corrupting document provider. */
public final class ConvertOutputProvider extends ContentProvider {
    static final Uri INPUT=Uri.parse("content://com.often591.modify.convertfixture/input.txt");
    static final Uri GOOD=Uri.parse("content://com.often591.modify.convertfixture/good.txt");
    static final Uri BAD=Uri.parse("content://com.often591.modify.convertfixture/bad.txt");
    static final byte[] SOURCE="Fixture output\n".getBytes(StandardCharsets.UTF_8);
    @Override public boolean onCreate(){return true;}
    private File file(Uri uri)throws FileNotFoundException{
        if((!INPUT.equals(uri)&&!GOOD.equals(uri)&&!BAD.equals(uri))||getContext()==null)throw new FileNotFoundException("Unsupported fixture");
        return new File(getContext().getCacheDir(),"convert-test-"+uri.getLastPathSegment());
    }
    @Override public synchronized ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        File f=file(uri);
        try{
            if(INPUT.equals(uri)&&"r".equals(mode)){
                try(FileOutputStream out=new FileOutputStream(f)){out.write(SOURCE);}
            }else if(BAD.equals(uri)&&"r".equals(mode)){
                try(RandomAccessFile corrupt=new RandomAccessFile(f,"rw")){
                    if(corrupt.length()>0){int value=corrupt.read();corrupt.seek(0);corrupt.write(value^1);}
                }
            }else if(!"r".equals(mode)){
                if(INPUT.equals(uri)||!("w".equals(mode)||"wt".equals(mode)))throw new FileNotFoundException("Unsupported output mode");
                return ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_CREATE|ParcelFileDescriptor.MODE_TRUNCATE|ParcelFileDescriptor.MODE_WRITE_ONLY);
            }
            return ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY);
        }catch(IOException error){throw new FileNotFoundException(error.toString());}
    }
    @Override public String getType(Uri uri){return "text/plain";}
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sortOrder){
        try{
            File f=file(uri);String[] columns=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;
            MatrixCursor result=new MatrixCursor(columns);Object[] row=new Object[columns.length];
            for(int i=0;i<columns.length;i++){if(OpenableColumns.DISPLAY_NAME.equals(columns[i]))row[i]=uri.getLastPathSegment();else if(OpenableColumns.SIZE.equals(columns[i]))row[i]=INPUT.equals(uri)?SOURCE.length:f.length();}
            result.addRow(row);return result;
        }catch(FileNotFoundException error){return null;}
    }
    @Override public Uri insert(Uri uri,ContentValues values){throw new UnsupportedOperationException();}
    @Override public int update(Uri uri,ContentValues values,String selection,String[] args){throw new UnsupportedOperationException();}
    @Override public int delete(Uri uri,String selection,String[] args){throw new UnsupportedOperationException();}
}
