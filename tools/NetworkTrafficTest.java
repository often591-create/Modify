package com.often591.modify;
final class NetworkTrafficTest{
    static int n;
    static void check(boolean ok){if(!ok)throw new AssertionError("Network case "+n);n++;}
    static String row(String name,long rx,long tx){return name+": "+rx+" 1 0 0 0 0 0 0 "+tx+" 2 0 0 0 0 0 0\n";}
    static String data(String... rows){return "Inter-|   Receive | Transmit\n face |bytes packets errs drop fifo frame compressed multicast|bytes packets errs drop fifo colls carrier compressed\n"+String.join("",rows);}
    public static void main(String[] args){
        Object a=new Object(),b=new Object();
        NetworkTraffic.Snapshot x=NetworkTraffic.interfaces(data(row("wlan0",1000,2000),row("lo",1,1)),a,1000);
        NetworkTraffic.Snapshot y=NetworkTraffic.interfaces(data(row("wlan0",3048,6096),row("lo",1,1),row("tun0",10,20)),a,2000);
        check(x!=null&&y!=null&&y.rows.size()==3);
        NetworkTraffic.Rate rate=NetworkTraffic.rate(x,y,"wlan0");check(rate.rx==2048&&rate.tx==4096);
        check(NetworkTraffic.rate(x,y,"lo").rx==0);
        check(NetworkTraffic.rate(x,y,"tun0")==null);
        check(NetworkTraffic.rate(x,NetworkTraffic.interfaces(data(row("wlan0",3048,6096)),b,2000),"wlan0")==null);
        check(NetworkTraffic.rate(x,NetworkTraffic.interfaces(data(row("wlan0",999,6096)),a,2000),"wlan0")==null);
        check(NetworkTraffic.rate(x,NetworkTraffic.interfaces(data(row("wlan0",3048,6096)),a,1050),"wlan0")==null);
        check(NetworkTraffic.rate(x,NetworkTraffic.interfaces(data(row("wlan0",3048,6096)),a,40000),"wlan0")==null);
        check(NetworkTraffic.rate(x,NetworkTraffic.interfaces(data(row("wlan0",3048,6096)),a,999),"wlan0")==null);
        check(NetworkTraffic.interfaces(data(row("wlan0",Long.MAX_VALUE,Long.MAX_VALUE)),a,2000)!=null);
        check(NetworkTraffic.interfaces(data(row("wlan0",1,1),row("wlan0",2,2)),a,2000)==null);
        check(NetworkTraffic.interfaces(data(row("wlan0",-1,1)),a,2000)==null);
        check(NetworkTraffic.interfaces(data("wlan0: 1 2\n"),a,2000)==null);
        check(NetworkTraffic.interfaces(data(row("wlan0",1,1))+"[输出已截断]",a,2000)==null);
        check(NetworkTraffic.interfaces("Permission denied",a,2000)==null);
        check(NetworkTraffic.interfaces(data(row("wlan0",1,1)),null,2000)==null);
        check(NetworkTraffic.total(-1,1,2000)==null);
        NetworkTraffic.Snapshot first=NetworkTraffic.total(10,20,1000),next=NetworkTraffic.total(1034,2068,2000);
        check(NetworkTraffic.rate(first,next,"device").rx==1024);
        check(NetworkTraffic.rate(x,next,"device")==null);
        check(NetworkTraffic.report(x,y).contains("2.00 KiB/s")&&NetworkTraffic.report(x,y).contains("等待可比较采样"));
        check(NetworkTraffic.report(first,next).contains("TrafficStats"));
        NetworkTraffic.Window w = new NetworkTraffic.Window();
        w.add(first); w.add(next); w.add(NetworkTraffic.total(1034,2068,5000));
        double[] metrics = w.metrics("device");
        check(metrics[0]==2 && metrics[1]==4 && metrics[2]==256 && metrics[3]==512);
        check(metrics[4]==1024 && metrics[5]==2048);
        w.add(NetworkTraffic.total(1,2,6000));
        check(w.metrics("device")==null);
        for(int i=1;i<=40;i++) w.add(NetworkTraffic.total(i+1,i+2,6000+i*1000));
        check(w.metrics("device")[0]==30);
        w.add(null);
        check(w.metrics("device")==null);
        System.out.println("NetworkTraffic: "+n+" rate, reset, scope and malformed-counter checks passed");
    }
}
