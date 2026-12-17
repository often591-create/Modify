package com.often591.modify.wifi.ui;

final class TrafficPeriod {
    final long millis,rx,tx;
    TrafficPeriod(long millis,long rx,long tx){
        this.millis=millis;this.rx=rx;this.tx=tx;
    }
    double down(){return millis<=0?Double.NaN:rx*1000.0/millis;}
    double up(){return millis<=0?Double.NaN:tx*1000.0/millis;}
    TrafficPeriod after(TrafficPeriod mark){
        if(mark==null||mark.millis>=millis||mark.rx>rx||mark.tx>tx)return null;
        return new TrafficPeriod(millis-mark.millis,rx-mark.rx,tx-mark.tx);
    }
    static long floorSeconds(long bytes,int cap){
        if(bytes<=0||cap<=0)return 0;
        return 1+(bytes-1)/cap;
    }
}
