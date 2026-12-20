package com.often591.modify;

import java.util.*;
import java.util.regex.*;

/** SurfaceFlinger present times (column two), not refresh rate or the overlay window. */
final class GameFrames {
    private static final Pattern WRAPPED=Pattern.compile("^RequestedLayerState\\{(.+?#\\d+)(?:\\s+.*)?\\}$");
    private static final Pattern ROW=Pattern.compile("(?m)^\\s*\\d+[ \\t]+(\\d+)[ \\t]+\\d+[ \\t]*\\r?$");
    // Android 17 can prefix SurfaceView with the hex identity of its owner.
    // Keep that identity for --latency, but never match "Background for ..." or a window title.
    private static final Pattern SURFACE=Pattern.compile("^(?:[0-9a-fA-F]{1,16} +)?SurfaceView(?:\\[| |\\()");
    private static boolean isSurface(String name){return SURFACE.matcher(name).find();}
    static List<String> candidates(String dump,String pkg){
        if(!AccessPolicy.validPackage(pkg))return Collections.emptyList();
        List<String> surfaces=new ArrayList<>(),windows=new ArrayList<>();
        Pattern owner=Pattern.compile("(?:^|[ \\[(]|^VRI-)"+Pattern.quote(pkg)+"/");
        for(String line:dump.split("\\r?\\n")){
            Matcher wrapped=WRAPPED.matcher(line);
            String name=wrapped.matches()?wrapped.group(1):line;
            if(name.length()>512||name.startsWith("-")||name.contains("ActivityRecord")||
                name.contains("InputSink")||name.contains("Snapshot")||!owner.matcher(name).find())continue;
            if(isSurface(name)){
                if(name.contains("BLAST"))surfaces.add(0,name);else surfaces.add(name);
            }else if(name.startsWith("VRI-")||name.startsWith(pkg+"/")||name.contains(" "+pkg+"/")){
                if(name.startsWith("VRI-"))windows.add(0,name);else windows.add(name);
            }
        }
        // Never report a menu/window rate as gameplay when a game surface exists.
        return surfaces.isEmpty()?windows:surfaces;
    }
    static final class Sample {
        final double fps,p95,p99,worst,slowPercent,seconds;
        final int intervals,slow;
        final long[] durations;
        final long last;
        Sample(long[] gaps,int n,long span,long last){
            this.last=last;intervals=n;fps=n*1e9/span;
            Arrays.sort(gaps,0,n);
            durations=Arrays.copyOf(gaps,n);
            p95=gaps[(95*n+99)/100-1]/1e6;
            int count=0;
            for(int i=0;i<n;i++)if(gaps[i]>33333333L)count++;
            slow=count;
            seconds=span/1e9;
            p99=gaps[(99*n+99)/100-1]/1e6;
            worst=gaps[n-1]/1e6;
            slowPercent=100d*count/n;
        }
    }
    static Sample parse(String raw,long now,long since){
        long[] gaps=new long[256];
        int n=0;long first=0,last=0;
        Matcher m=ROW.matcher(raw);
        while(m.find()){
            long t;
            try{t=Long.parseLong(m.group(1));}catch(NumberFormatException bad){continue;}
            if(t<=0||t>now||t<=last||now-t>1_000_000_000L||t<since)continue;
            if(last==0)first=t;
            else if(n<gaps.length)gaps[n++]=t-last;
            else return null;
            last=t;
        }
        if(n<2||last<=since||now-last>500_000_000L||last-first<100_000_000L)return null;
        return new Sample(gaps,n,last-first,last);
    }
    interface Query {String query(String... args);}
    private final Query query;
    GameFrames(){this(args->{
        Shell.Result r=Shell.runNow(args);
        return r.ok&&BoundedCommandOutput.isComplete(r.output)?r.output:"";
    });}
    GameFrames(Query query){this.query=query;}
    private String cached;
    private String bound="";
    private long last;
    private int misses;
    // Explicit opt-in for the test that measures Android Settings, never the game overlay.
    Sample read(String pkg){return read(pkg,false);}
    Sample readGame(String pkg){return read(pkg,true);}
    private Sample read(String pkg,boolean surfaceOnly){
        if(!AccessPolicy.validPackage(pkg))return null;
        if(!pkg.equals(bound)){bound=pkg;cached=null;last=0;misses=0;}
        if(surfaceOnly&&cached!=null&&!isSurface(cached)){cached=null;misses=0;last=0;}
        if(cached!=null){
            Sample sample=sample(cached);
            if(sample!=null){misses=0;return sample;}
            if(++misses<2)return null;
            cached=null;misses=0;
        }
        String list=query.query("dumpsys","SurfaceFlinger","--list");
        int tried=0;
        for(String layer:candidates(list,pkg)){
            if(surfaceOnly&&!isSurface(layer))continue;
            if(++tried>3)break;
            Sample s=sample(layer);
            if(s!=null){cached=layer;return s;}
        }
        return null;
    }
    private Sample sample(String layer){
        String raw=query.query("dumpsys","SurfaceFlinger","--latency",layer);
        Sample s=parse(raw,System.nanoTime(),last);
        if(s!=null)last=s.last;
        return s;
    }
}
