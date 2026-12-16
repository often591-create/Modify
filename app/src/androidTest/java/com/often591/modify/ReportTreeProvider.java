package com.often591.modify;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Test APK only. Read-only, fixed synthetic dumpstate and attachments. */
public final class ReportTreeProvider extends ContentProvider {
    @Override public boolean onCreate(){return true;}
    @Override public Cursor query(Uri uri,String[] projection,String where,String[] args,String order){
        MatrixCursor c=new MatrixCursor(new String[]{Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE});
        String id=DocumentsContract.getDocumentId(uri);
        if(id.equals("root")){
            c.addRow(new Object[]{"main","dumpstate.txt","text/plain"});
            c.addRow(new Object[]{"fs","FS",Document.MIME_TYPE_DIR});
            c.addRow(new Object[]{"no","no.log","text/plain"});
            c.addRow(new Object[]{"invalid","../unwanted","text/plain"});
            c.addRow(new Object[]{"other","image.png","image/png"});
        }else if(id.equals("fs"))c.addRow(new Object[]{"data","data",Document.MIME_TYPE_DIR});
        else if(id.equals("data"))c.addRow(new Object[]{"anr","anr",Document.MIME_TYPE_DIR});
        else if(id.equals("anr")){
            c.addRow(new Object[]{"trace","anr_01","text/plain"});
            c.addRow(new Object[]{"root","cycle",Document.MIME_TYPE_DIR});
        }
        return c;
    }
    @Override public synchronized ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        String id=DocumentsContract.getDocumentId(uri);
        if(!"r".equals(mode)||!"main".equals(id)&&!"trace".equals(id))throw new FileNotFoundException();
        String body="main".equals(id)?"== dumpstate: sample\nMemTotal: 1024 kB\n":"ANR in com.example.demo\n";
        File file=new File(getContext().getCacheDir(),"sample-"+id);
        try(FileOutputStream stream=new FileOutputStream(file)){stream.write(body.getBytes(StandardCharsets.UTF_8));}
        catch(IOException error){throw new FileNotFoundException();}
        return ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public String getType(Uri uri){return "text/plain";}
    @Override public Uri insert(Uri uri,ContentValues values){throw new UnsupportedOperationException();}
    @Override public int delete(Uri uri,String w,String[] args){throw new UnsupportedOperationException();}
    @Override public int update(Uri uri,ContentValues v,String w,String[] args){throw new UnsupportedOperationException();}
}
