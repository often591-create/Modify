package com.often591.modify;

import android.os.ParcelFileDescriptor;

interface IShellService {
    void destroy() = 16777114;
    String run(in String[] cmd) = 1;
    String install(in ParcelFileDescriptor apk, long size) = 2;
}
