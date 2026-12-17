package com.often591.modify;

import java.util.*;

/** Never save digests, file contents, storage permissions or operation side effects. */
final class SelectionTrail<T> {
    static final class Entry<T> {
        final List<T> order;
        final Set<T> selected;
        Entry(Collection<T> items,Collection<T> selected){
            order=new ArrayList<>(items);
            this.selected=new LinkedHashSet<>(selected);
            this.selected.retainAll(order);
        }
    }
    private final List<Entry<T>> entries=new ArrayList<>();
    private int pos=-1;
    boolean undo(){return pos>0;}
    boolean redo(){return pos+1<entries.size();}
    void record(Collection<T> items,Collection<T> selected){
        Entry<T> next=new Entry<>(items,selected);
        if(pos>=0&&next.order.equals(entries.get(pos).order)&&next.selected.equals(entries.get(pos).selected))return;
        entries.subList(pos+1,entries.size()).clear();
        entries.add(next);
        if(entries.size()>31)entries.remove(0);
        pos=entries.size()-1;
    }
    Entry<T> step(boolean forward){
        if(forward?!redo():!undo())return null;
        pos+=forward?1:-1;
        return entries.get(pos);
    }
}
