package com.often591.modify;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.MonthDay;
import java.util.*;

final class IncidentWindows {
    static final class Bucket {
        final String day;
        final int start,width;
        final IncidentIndex.Section section;
        final List<IncidentIndex.Event> events=new ArrayList<>();
        final Set<Long> lines=new HashSet<>();
        final Set<String> packages=new TreeSet<>();
        final int[] counts=new int[ReportEvidence.KINDS];
        Bucket(IncidentIndex.Event e,String day,int start,int width){
            this.day=day;this.start=start;this.width=width;section=e.section;
        }
        String range(){
            return day+" "+LocalTime.ofSecondOfDay(start)+" – "+LocalTime.ofSecondOfDay(start+width-1);
        }
        void add(IncidentIndex.Event e){
            events.add(e);lines.add(e.line);counts[e.kind]++;
            if(!e.owner.isEmpty())packages.add(e.owner.split(":",2)[0]);
        }
    }
    final List<Bucket> buckets=new ArrayList<>();
    int missing;
    IncidentWindows(Collection<IncidentIndex.Event> input,int seconds,boolean sameApp){
        if(seconds!=10&&seconds!=60&&seconds!=300)throw new IllegalArgumentException();
        Map<String,Bucket> bins=new HashMap<>();
        for(IncidentIndex.Event e:input){
            String stamp=e.stamp;
            int separator=stamp.indexOf(':')-3;
            if(separator!=5&&separator!=10||stamp.length()<separator+9){missing++;continue;}
            String day=stamp.substring(0,separator);
            int start;
            try{
                if(separator==5)MonthDay.parse("--"+day);else LocalDate.parse(day);
                int time=LocalTime.parse(stamp.substring(separator+1,separator+9)).toSecondOfDay();
                start=time-time%seconds;
            }catch(DateTimeException invalid){missing++;continue;}
            String key=day+" "+start+" "+(e.section==null?0:e.section.line);
            if(sameApp){
                if(e.owner.isEmpty()){missing++;continue;}
                key+=" "+e.owner.split(":",2)[0];
            }
            bins.computeIfAbsent(key,k->new Bucket(e,day,start,seconds)).add(e);
        }
        for(Bucket b:bins.values()){
            b.events.sort(Comparator.comparingLong(e->e.line));
            buckets.add(b);
        }
        buckets.sort(Comparator.<Bucket>comparingInt(b->b.lines.size()).reversed()
            .thenComparingLong(b->b.events.get(0).line));
    }
}
