package com.often591.modify;

import java.util.*;

/** Draft indexes, never permission-bearing URIs. Only apply when explicitly confirmed. */
final class BatchOrder {
    private final List<String> names;
    private final List<Integer> rows=new ArrayList<>();
    private final Deque<List<Integer>> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
    BatchOrder(List<String> names){
        this.names=new ArrayList<>(names);
        for(int i=0;i<names.size();i++)rows.add(i);
    }
    List<Integer> indices(){return new ArrayList<>(rows);}
    boolean canUndo(){return !undo.isEmpty();}
    boolean canRedo(){return !redo.isEmpty();}
    private void record(){
        if(undo.size()==40)undo.removeFirst();
        undo.addLast(indices());redo.clear();
    }
    void restore(boolean forward){
        Deque<List<Integer>> from=forward?redo:undo,to=forward?undo:redo;
        if(from.isEmpty())return;
        to.addLast(indices());rows.clear();rows.addAll(from.removeLast());
    }
    void move(int from,int to){
        if(from<0||to<0||from>=rows.size()||to>=rows.size()||from==to)return;
        record();Integer index=rows.remove(from);rows.add(to,index);
    }
    void remove(int index){
        if(rows.size()<=1||index<0||index>=rows.size())return;
        record();rows.remove(index);
    }
    // Failures refer to source positions, even after sorting or manual moves.
    int removable(Set<Integer> failed){
        int count=0;
        for(int index:rows)if(failed.contains(index))count++;
        return count==rows.size()?0:count;
    }
    void removeFailed(Set<Integer> failed){
        if(removable(failed)==0)return;
        record();
        rows.removeAll(failed);
    }
    List<Integer> preview(String spec){return preview(spec,false);}
    List<Integer> preview(String spec,boolean append){
        if(spec.length()>256)throw new IllegalArgumentException();
        List<Integer> next=new ArrayList<>();
        for(String raw:spec.replace('，',',').replace('–','-').split(",",-1)){
            String term=raw.trim();
            if(!term.matches("[1-9][0-9]?(?:\\s*-\\s*[1-9][0-9]?)?"))throw new IllegalArgumentException();
            String[] pair=term.split("\\s*-\\s*");
            int a=Integer.parseInt(pair[0]),b=Integer.parseInt(pair[pair.length-1]);
            if(Math.max(a,b)>rows.size())throw new IllegalArgumentException();
            for(int i=a;;i+=Integer.compare(b,a)){
                int id=rows.get(i-1);
                if(next.contains(id))throw new IllegalArgumentException();
                next.add(id);
                if(i==b)break;
            }
        }
        if(append)for(int id:rows)if(!next.contains(id))next.add(id);
        return next;
    }
    void arrange(String spec){arrange(spec,false);}
    void arrange(String spec,boolean append){
        List<Integer> next=preview(spec,append);
        if(!rows.equals(next)){record();rows.clear();rows.addAll(next);}
    }
    void sort(boolean reverse){
        if(rows.size()<2)return;
        record();
        if(reverse)Collections.reverse(rows);
        else rows.sort((a,b)->compare(names.get(a),names.get(b)));
    }
    private static boolean digit(char c){return c>='0'&&c<='9';}
    static int compare(String a,String b){
        int i=0,j=0;
        while(i<a.length()&&j<b.length()){
            char x=a.charAt(i),y=b.charAt(j);
            if(digit(x)&&digit(y)){
                int startA=i,startB=j;
                while(i<a.length()&&digit(a.charAt(i)))i++;
                while(j<b.length()&&digit(b.charAt(j)))j++;
                int ia=startA,ib=startB;
                while(ia<i-1&&a.charAt(ia)=='0')ia++;
                while(ib<j-1&&b.charAt(ib)=='0')ib++;
                int length=Integer.compare(i-ia,j-ib);
                if(length!=0)return length;
                while(ia<i){
                    int diff=a.charAt(ia++)-b.charAt(ib++);
                    if(diff!=0)return diff;
                }
                int padding=Integer.compare(i-startA,j-startB);
                if(padding!=0)return padding;
            }else{
                int diff=Character.toLowerCase(x)-Character.toLowerCase(y);
                if(diff!=0)return diff;
                i++;j++;
            }
        }
        return Integer.compare(a.length()-i,b.length()-j);
    }
}
