package com.often591.modify;

import java.util.ArrayList;
import java.util.List;

/** A plan over the currently selected rows only. No handles to open streams. */
final class BatchRecovery<T> {
    enum Issue { NONE, PENDING, DENIED, MISSING, SIZE, READ }
    final List<T> retry=new ArrayList<>();
    boolean hash, mixed;
    long knownBytes;
    int unknown, retained;
    private long batch=-1;

    void add(T key,Issue issue,boolean full,long size,long scan){
        if(issue==Issue.NONE){
            retained++;
            if(full){
                if(batch!=-1&&batch!=scan)mixed=true;
                batch=scan;
            }
            return;
        }
        retry.add(key);
        hash|=full;
        if(size<0)unknown++;
        else if(knownBytes>=0)knownBytes=Long.MAX_VALUE-knownBytes<size?-1:knownBytes+size;
    }
    static Issue failure(Exception error){
        if(error instanceof SecurityException)return Issue.DENIED;
        if(error instanceof java.io.FileNotFoundException)return Issue.MISSING;
        if(error instanceof SizeChange)return Issue.SIZE;
        return Issue.READ;
    }
    static final class SizeChange extends java.io.IOException {}
    static void verifyLength(long reported,long actual)throws SizeChange{
        if(actual<0||reported>=0&&reported!=actual)throw new SizeChange();
    }
}
