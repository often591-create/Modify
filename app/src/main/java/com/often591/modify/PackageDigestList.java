package com.often591.modify;

import java.util.*;

/** Compare a multiset of content hashes. No file is opened using a name from pasted text. */
final class PackageDigestList {
    static final int MAX=65536;
    static final class Result {
        final List<Integer> unlisted=new ArrayList<>();
        // Each nonblank source line consumes at most one component, including repeated hashes.
        final Map<Integer,Integer> byLine=new LinkedHashMap<>();
        int matches,extra,invalid;
        boolean complete(){return matches>0&&extra==0&&invalid==0&&unlisted.isEmpty();}
    }
    static Result check(List<String> parts,String text){
        if(text==null||text.length()>MAX)throw new IllegalArgumentException();
        Result result=new Result();
        Map<String,Deque<Integer>> partsByHash=new HashMap<>();
        for(int i=0;i<parts.size();i++)partsByHash.computeIfAbsent(parts.get(i),k->new ArrayDeque<>()).add(i);
        boolean[] used=new boolean[parts.size()];
        int number=0;
        for(String line:text.split("\\r?\\n")){
            number++;
            if(number==1&&line.startsWith("\ufeff"))line=line.substring(1);
            if(line.trim().isEmpty())continue;
            String digest=FileIntegrity.expected(line);
            if(digest==null){
                String[] pair=FileIntegrity.checksumLine(line);
                if(pair!=null)digest=pair[0];
            }
            int id;
            if(digest==null||digest.length()!=64){result.invalid++;id=-2;}
            else{
                Deque<Integer> available=partsByHash.get(digest);
                if(available==null||available.isEmpty()){result.extra++;id=-1;}
                else{id=available.removeFirst();used[id]=true;result.matches++;}
            }
            result.byLine.put(number,id);
        }
        for(int i=0;i<parts.size();i++)if(!used[i])result.unlisted.add(i);
        return result;
    }
}
