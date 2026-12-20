package com.often591.modify;

import java.util.List;

final class TraceRanges {
    static final class Part {
        int valid,temperatures;
        double frames,seconds,temperature;
        double fps(){return seconds>0?frames/seconds:Double.NaN;}
        double heat(){return temperatures>0?temperature/temperatures:Double.NaN;}
        void add(double[] row){
            if(!(row[21]>0&&row[26]>0&&Double.isFinite(row[21])&&Double.isFinite(row[26])))return;
            valid++;frames+=row[21];seconds+=row[26];
            if(Double.isFinite(row[3])){temperature+=row[3];temperatures++;}
        }
    }
    final Part first=new Part(),last=new Part();
    final boolean comparable;
    TraceRanges(List<double[]> data){
        int half=data.size()/2;
        for(int i=0;i<half;i++){
            first.add(data.get(i));
            last.add(data.get(data.size()-half+i));
        }
        comparable=half>=5&&Math.min(first.valid,last.valid)>=.8*half&&Math.min(first.seconds,last.seconds)>=3;
    }
    boolean warmerDrop(){
        return comparable&&last.fps()<=first.fps()*.9&&first.temperatures==first.valid&&last.temperatures==last.valid&&last.heat()-first.heat()>=2;
    }
    boolean gain(){return comparable&&last.fps()>=first.fps()*1.1;}
}
