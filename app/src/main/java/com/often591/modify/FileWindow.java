package com.often591.modify;

final class FileWindow {
    static final long DAY=86400000L;
    static boolean matches(long timestamp,long now,int window){
        if(window==0)return true;
        if(timestamp<=0||timestamp>now)return window==5;
        long age=now-timestamp;
        switch(window){
            case 1:return age<DAY;
            case 2:return age<7*DAY;
            case 3:return age<30*DAY;
            case 4:return age>=30*DAY;
            default:return false;
        }
    }
    static int compare(long a,long b,long now,boolean newest){
        boolean x=a>0&&a<=now,y=b>0&&b<=now;
        if(!x||!y)return Boolean.compare(y,x);
        return newest?Long.compare(b,a):Long.compare(a,b);
    }
}
