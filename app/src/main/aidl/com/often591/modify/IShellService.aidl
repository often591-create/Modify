package com.often591.modify;

import android.os.ParcelFileDescriptor;

interface IShellService {
    void destroy() = 16777114;
    String run(in String[] cmd) = 1;
    String install(in ParcelFileDescriptor apk, long size) = 2;
    String fileList(String path, int offset) = 3;
    String fileOperation(String operation, String source, String destination) = 4;
    // Legacy transaction ID reserved: new previews are rejected; status/rollback remain for old records.
    String displayPreview(String token, String kind, String value, String restoreValue) = 5;
    String displayDecision(String token, boolean keep) = 6;
    String displayStatus(String token) = 7;
    String installCreate(long totalSize) = 8;
    String installWrite(int session, String name, in ParcelFileDescriptor apk, long size) = 9;
    String installFinish(int session, boolean commit) = 10;
    String importObb(String target, in ParcelFileDescriptor source, long size, String sha256) = 11;
    String screenshot(in ParcelFileDescriptor output) = 12;
    String record(in ParcelFileDescriptor output, int seconds, String token) = 13;
    String stopCapture(String token) = 14;
}
