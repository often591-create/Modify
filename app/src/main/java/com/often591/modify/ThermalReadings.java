package com.often591.modify;
import java.util.*;
import java.util.regex.*;

/** Use only live HAL records. Cached values and throttle thresholds do not represent a live measurement. */
final class ThermalReadings {
    private static final Pattern ROW=Pattern.compile("Temperature\\{mValue=(-?\\d+(?:\\.\\d+)?),\\s*mType=(\\d+),\\s*mName=[^{}\\r\\n]+,\\s*mStatus=\\d+\\}");
    static double[] parse(String raw){
        double[] out={Double.NaN,Double.NaN,Double.NaN};
        if(raw==null||raw.length()>400000||!BoundedCommandOutput.isComplete(raw))return out;
        boolean current=false;
        for(String line:raw.split("\\r?\\n")){
            String s=line.trim();
            if(s.equals("Current temperatures from HAL:")){current=true;continue;}
            if(!current||s.isEmpty())continue;
            if(!s.startsWith("Temperature{"))break;
            Matcher m=ROW.matcher(s);
            if(!m.matches())continue;
            int i="0".equals(m.group(2))?0:"1".equals(m.group(2))?1:"3".equals(m.group(2))?2:-1;
            if(i<0)continue;
            double sample=Double.parseDouble(m.group(1));
            if(sample>=-60&&sample<=180&&(!Double.isFinite(out[i])||sample>out[i]))out[i]=sample;
        }
        return out;
    }
}