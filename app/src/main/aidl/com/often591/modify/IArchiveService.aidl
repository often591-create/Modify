package com.often591.modify;

import android.os.Bundle;
import android.os.ParcelFileDescriptor;

/** Private process boundary: bounded metadata and at most 64 KiB per read. */
interface IArchiveService {
    Bundle begin(String owner);
    Bundle open(String owner, in ParcelFileDescriptor source, int format);
    Bundle next(String owner, int session);
    Bundle read(String owner, int session, int length);
    Bundle close(String owner, int session);
    Bundle finish(String owner);
    oneway void abort(String owner);
}
