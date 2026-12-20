package com.often591.modify;

import java.util.*;

/** Memory only, bounded per endpoint. A failed sample never replaces a good baseline. */
final class FleetHistory {
    private final Map<String,Deque<String>> history=new LinkedHashMap<>();
    void add(String endpoint,String entry){
        Deque<String> samples=history.remove(endpoint);
        if(samples==null)samples=new ArrayDeque<>();
        if(samples.size()==6)samples.removeFirst();
        samples.addLast(entry);
        if(history.size()>=12)history.remove(history.keySet().iterator().next());
        history.put(endpoint,samples);
    }
    void clear(){history.clear();}
    int size(){return history.size();}
    boolean isEmpty(){return history.isEmpty();}
    String report(){
        List<String> sections=new ArrayList<>();
        for(Map.Entry<String,Deque<String>> e:history.entrySet()){
            Deque<String> data=e.getValue();
            String first=data.getFirst(),last=data.getLast();
            StringBuilder block=new StringBuilder(e.getKey()).append("   × ").append(data.size()).append("\n");
            if(data.size()>1){
                String[] left=first.split("\n"),right=last.split("\n");
                for(int i=1;i<Math.min(left.length,right.length);i++)if(!left[i].equals(right[i]))
                    block.append(left[i]).append(" → ").append(right[i]).append("\n");
            }
            Iterator<String> it=data.descendingIterator();
            while(it.hasNext())block.append("\n").append(it.next()).append("\n");
            sections.add(block.toString());
        }
        return String.join("\n\n",sections);
    }
}
