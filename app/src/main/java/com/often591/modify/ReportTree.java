package com.often591.modify;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import java.io.*;
import java.util.HashSet;
import java.util.Set;

/** Read through a user-selected tree grant only. No raw filesystem path or persisted grant. */
final class ReportTree {
    private final ContentResolver resolver;
    private final Uri tree;
    private final ReportBundle bundle;
    private final Set<String> seen=new HashSet<>();
    private int nodes;
    private final android.os.CancellationSignal signal;
    interface Progress { InputStream wrap(InputStream stream); }
    private final Progress progress;

    ReportTree(ContentResolver resolver,Uri tree,ReportBundle bundle,Progress progress,android.os.CancellationSignal signal){
        this.resolver=resolver;this.tree=tree;this.bundle=bundle;this.progress=progress;this.signal=signal;
    }

    void read()throws IOException{
        if(!DocumentsContract.isTreeUri(tree))throw new IOException();
        bundle.kind="FOLDER";
        String id=DocumentsContract.getTreeDocumentId(tree);
        seen.add(id);
        walk(id,"",0);
    }

    private void walk(String id,String prefix,int depth)throws IOException{
        ReportBundle.check();
        if(depth>32)throw new BugReportFiles.Invalid("depth");
        Uri list=DocumentsContract.buildChildDocumentsUriUsingTree(tree,id);
        String[] fields={Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE};
        try(Cursor cursor=resolver.query(list,fields,null,null,null,signal)){
            if(cursor==null)throw new IOException();
            android.os.Bundle extras=cursor.getExtras();
            if(extras!=null&&extras.getBoolean(DocumentsContract.EXTRA_LOADING,false))throw new BugReportFiles.Invalid("loading");
            int doc=cursor.getColumnIndexOrThrow(fields[0]);
            int label=cursor.getColumnIndexOrThrow(fields[1]);
            int mime=cursor.getColumnIndexOrThrow(fields[2]);
            while(cursor.moveToNext()){
                ReportBundle.check();
                if(++nodes>ReportBundle.MAX_FILES)throw new BugReportFiles.Invalid("tooManyEntries");
                String child=cursor.getString(doc),name=cursor.getString(label);
                if(name==null||child==null||name.indexOf('/')>=0||!BugReportFiles.safePath(prefix+name)||!seen.add(child)){
                    bundle.skip("—",ReportBundle.UNSAFE);continue;
                }
                String relative=prefix+name;
                if(Document.MIME_TYPE_DIR.equals(cursor.getString(mime))){
                    try{walk(child,relative+"/",depth+1);}
                    catch(SecurityException denied){bundle.skip(relative,ReportBundle.UNREADABLE);}
                }else if(!ReportBundle.candidate(relative)&&!ReportBundle.zipCandidate(relative)&&!ReportBundle.packedText(relative))
                    bundle.skip(relative,ReportBundle.OTHER);
                else{
                    InputStream input;
                    try{input=resolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree,child));}
                    catch(FileNotFoundException|SecurityException denied){input=null;}
                    if(input==null){bundle.skip(relative,ReportBundle.UNREADABLE);continue;}
                    try(InputStream stream=progress.wrap(input)){bundle.file(relative,stream,false);}
                }
            }
        }
    }
}
