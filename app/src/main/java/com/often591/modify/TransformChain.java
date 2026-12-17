package com.often591.modify;

import java.time.ZoneId;
import java.util.*;

final class TransformChain {
    static final int LIMIT=8;
    static final class Failed extends Exception {
        final int line,step;
        Failed(int l,int s){line=l;step=s;}
    }
    final List<Integer> steps=new ArrayList<>();
    boolean lines;
    TransformChain(){}
    TransformChain(String stored){
        if(!stored.matches("[01](,[0-9]|,1[0-9]){0,8}"))throw new IllegalArgumentException();
        String[] parts=stored.split(",");
        lines=parts[0].equals("1");
        for(int i=1;i<parts.length;i++)steps.add(Integer.parseInt(parts[i]));
    }
    String save(){
        StringBuilder out=new StringBuilder(lines?"1":"0");
        for(int op:steps)out.append(',').append(op);
        return out.toString();
    }
    String apply(String input,int bits,ZoneId zone)throws Failed{
        if(steps.isEmpty()||steps.size()>LIMIT||input.length()>LocalCodec.MAX)throw new Failed(0,0);
        String[] records=lines?input.split("\\r\\n|\\r|\\n",-1):new String[]{input};
        if(records.length>512)throw new Failed(513,0);
        StringBuilder out=new StringBuilder();
        for(int row=0;row<records.length;row++){
            if(row>0)out.append('\n');
            String value=records[row];
            if(lines&&value.isEmpty())continue;
            for(int i=0;i<steps.size();i++){
                try{value=LocalCodec.run(steps.get(i),value,bits,zone);}
                catch(Exception invalid){throw new Failed(row+1,i+1);}
                if(value.length()>LocalCodec.MAX||out.length()+value.length()>65536)
                    throw new Failed(row+1,i+1);
            }
            out.append(value);
        }
        if(out.length()>65536)throw new Failed(records.length,steps.size());
        return out.toString();
    }
}
