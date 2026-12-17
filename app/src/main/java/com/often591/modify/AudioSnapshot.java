package com.often591.modify;

import java.util.*;

final class AudioSnapshot {
    final String time,text;
    final List<String> blocks;
    AudioSnapshot(String time,String text){
        this.time=time;this.text=text;
        blocks=new ArrayList<>(Arrays.asList(text.split("\n\n")));
        Collections.sort(blocks);
    }
    boolean same(AudioSnapshot other){return other!=null&&blocks.equals(other.blocks);}
    String difference(AudioSnapshot other){
        List<String> rest=new ArrayList<>(blocks);
        for(String block:other.blocks)rest.remove(block);
        return String.join("\n\n",rest);
    }
    @Override public String toString(){return time+"\n"+text;}
}
