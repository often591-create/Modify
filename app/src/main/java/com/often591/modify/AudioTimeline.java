package com.often591.modify;

import java.util.*;

final class AudioTimeline {
    static final class Point {
        final long at;
        final AudioSnapshot sample;
        final int session;
        Point(long at,AudioSnapshot sample,int session){this.at=at;this.sample=sample;this.session=session;}
    }
    static final class Span {
        final Point first;
        long end;
        int count;
        Span(Point p){first=p;}
    }
    private int session;
    private final Deque<Point> data=new ArrayDeque<>();
    void pause(){session++;}
    void clear(){data.clear();}
    void add(long at,AudioSnapshot value){
        if(data.size()==60)data.removeFirst();
        data.addLast(new Point(at,value,session));
    }
    List<Span> spans(){
        List<Span> result=new ArrayList<>();
        Span span=null;
        for(Point p:data){
            if(span==null||span.first.session!=p.session||p.at<span.end||p.sample==null||!p.sample.same(span.first.sample)){
                span=new Span(p);result.add(span);
            }
            span.end=p.at;span.count++;
        }
        Collections.reverse(result);return result;
    }
}
