package com.often591.modify;

import java.util.*;
import java.text.SimpleDateFormat;

final class WorldZone {
    final String id,label;
    final int offset;
    WorldZone(TimeZone zone,long instant,SimpleDateFormat display){
        id=zone.getID();
        offset=zone.getOffset(instant);
        display.setTimeZone(zone);
        label=id.replace('_',' ')+" · "+offsetText(offset)+"\n"+display.format(new Date(instant));
    }
    static String offsetText(int millis){
        int minutes=Math.abs(millis/60000);
        return String.format(Locale.ROOT,"UTC%s%02d:%02d",millis<0?"-":"+",minutes/60,minutes%60);
    }
    static List<WorldZone> list(long instant,Locale locale,boolean use24){
        SimpleDateFormat display=new SimpleDateFormat(use24?"EEE HH:mm":"EEE hh:mm a",locale);
        List<WorldZone> result=new ArrayList<>();
        for(String id:TimeZone.getAvailableIDs())result.add(new WorldZone(TimeZone.getTimeZone(id),instant,display));
        result.sort(Comparator.comparingInt((WorldZone z)->z.offset).thenComparing(z->z.id));
        return result;
    }
}
