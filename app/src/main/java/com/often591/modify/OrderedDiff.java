package com.often591.modify;

import java.util.*;

/** LCS using two score rows and one packed direction bit per cell (under 2 MiB at 4,000 lines). */
final class OrderedDiff {
    final List<String> edits=new ArrayList<>();
    int added,removed;
    OrderedDiff(String[] a,String[] b){
        if(a.length>4000||b.length>4000)throw new IllegalArgumentException();
        int n=b.length;
        int[] next=new int[n+1],current=new int[n+1];
        BitSet drop=new BitSet(a.length*n);
        for(int i=a.length-1;i>=0;i--){
            for(int j=n-1;j>=0;j--){
                if(a[i].equals(b[j]))current[j]=next[j+1]+1;
                else if(next[j]>=current[j+1]){
                    drop.set(i*n+j);current[j]=next[j];
                }else current[j]=current[j+1];
            }
            int[] swap=next;next=current;current=swap;
        }
        int i=0,j=0;
        while(i<a.length||j<n){
            if(i<a.length&&j<n&&a[i].equals(b[j])){i++;j++;}
            else if(j==n||i<a.length&&drop.get(i*n+j)){
                edits.add("− A"+(i+1)+"  "+a[i]);i++;removed++;
            }else{
                edits.add("+ B"+(j+1)+"  "+b[j]);j++;added++;
            }
        }
    }
}
