package com.often591.modify;

import java.util.*;

/** Read-only network byte counters; rates need two comparable monotonic observations. */
final class NetworkTraffic {
    private static final Object PUBLIC=new Object();
    private NetworkTraffic(){}
    static final class Bytes {
        final long rx,tx;
        Bytes(long rx,long tx){this.rx=rx;this.tx=tx;}
    }
    static final class Snapshot {
        final boolean shell;final Object identity;final long at;final Map<String,Bytes> rows;
        Snapshot(boolean shell,Object identity,long at,Map<String,Bytes> rows){
            this.shell=shell;this.identity=identity;this.at=at;this.rows=Collections.unmodifiableMap(new TreeMap<>(rows));
        }
    }
    static final class Rate {
        final double rx,tx;
        Rate(double rx,double tx){this.rx=rx;this.tx=tx;}
    }
    static Snapshot total(long rx,long tx,long at){
        if(rx<0||tx<0||at<0)return null;
        return new Snapshot(false,PUBLIC,at,Collections.singletonMap("device",new Bytes(rx,tx)));
    }
    static Snapshot interfaces(String raw,Object session,long at){
        if(session==null||at<0||!BoundedCommandOutput.isComplete(raw)||raw.length()>65536)return null;
        String[] lines=raw.split("\\r?\\n");
        if(lines.length<3||!lines[0].contains("Inter-|")||!lines[0].contains("Receive")||!lines[0].contains("Transmit")
                ||!lines[1].contains("face")||!lines[1].contains("bytes"))return null;
        Map<String,Bytes> rows=new TreeMap<>();
        for(int i=2;i<lines.length;i++){
            String line=lines[i].trim();if(line.isEmpty())continue;
            int colon=line.lastIndexOf(':');if(colon<=0)return null;
            String name=line.substring(0,colon).trim();
            if(!name.matches("[A-Za-z0-9_.:@-]{1,64}")||rows.containsKey(name)||rows.size()>=128)return null;
            String[] fields=line.substring(colon+1).trim().split("\\s+");
            if(fields.length!=16)return null;
            long rx=-1,tx=-1;
            try{for(int j=0;j<16;j++){
                if(!fields[j].matches("[0-9]+"))return null;
                long value=Long.parseLong(fields[j]);
                if(j==0)rx=value;else if(j==8)tx=value;
            }}catch(NumberFormatException invalid){return null;}
            rows.put(name,new Bytes(rx,tx));
        }
        return rows.isEmpty()?null:new Snapshot(true,session,at,rows);
    }
    static Rate rate(Snapshot previous,Snapshot current,String name){
        if(previous==null||current==null||previous.identity!=current.identity||previous.shell!=current.shell
                ||current.at<=previous.at)return null;
        long elapsed=current.at-previous.at;
        if(elapsed<250||elapsed>30000)return null;
        Bytes before=previous.rows.get(name),after=current.rows.get(name);
        if(before==null||after==null||after.rx<before.rx||after.tx<before.tx)return null;
        return new Rate((after.rx-before.rx)*1000d/elapsed,(after.tx-before.tx)*1000d/elapsed);
    }
    /** Last 30 contiguous intervals per interface. Weight averages by elapsed time. */
    static final class Window {
        private final ArrayDeque<Snapshot> history = new ArrayDeque<>();
        void reset() { history.clear(); }
        void add(Snapshot current) {
            if (current == null) { reset(); return; }
            if (history.size() == 31) history.removeFirst();
            history.addLast(current);
        }
        double[] metrics(String name) {
            Iterator<Snapshot> it = history.descendingIterator();
            if (!it.hasNext()) return null;
            Snapshot newest = it.next(), right = newest;
            double peakRx = 0, peakTx = 0;
            int n = 0;
            while (it.hasNext()) {
                Snapshot left = it.next();
                Rate r = rate(left, right, name);
                if (r == null) break;
                peakRx = Math.max(peakRx, r.rx);
                peakTx = Math.max(peakTx, r.tx);
                right = left;
                n++;
            }
            if (n == 0) return null;
            Bytes end = newest.rows.get(name), start = right.rows.get(name);
            double seconds = (newest.at - right.at) / 1000d;
            return new double[]{n, seconds, (end.rx-start.rx)/seconds, (end.tx-start.tx)/seconds,
                    peakRx, peakTx};
        }
    }
    static String report(Snapshot previous,Snapshot current){
        StringBuilder text=new StringBuilder(current.shell?
                "Shizuku · /proc/net/dev 接口计数器\n接口可能包含 VPN 或叠加流量，不直接相加。\n":
                "Android TrafficStats · 装置总计（不代表单个应用或计费流量）\n");
        for(Map.Entry<String,Bytes> e:current.rows.entrySet()){
            String name=e.getKey();Bytes bytes=e.getValue();Rate rate=rate(previous,current,name);
            text.append('\n').append(name).append(" · ");
            if(rate==null)text.append("等待可比较采样（新接口／计数器重置）");
            else text.append(String.format(Locale.ROOT,"↓ %.2f KiB/s  ↑ %.2f KiB/s",rate.rx/1024d,rate.tx/1024d));
            text.append(String.format(Locale.ROOT,"\n累计 ↓ %.2f MiB  ↑ %.2f MiB\n",bytes.rx/1048576d,bytes.tx/1048576d));
        }
        return text.toString();
    }
}
