package com.often591.modify;

import java.util.*;

/** Compare a multiset of content hashes. No file is opened using a name from pasted text. */
final class PackageDigestList {
    static final int MAX=65536;
    static final class Result {
        final List<Integer> unlisted=new ArrayList<>();
        int matches,extra,invalid;
        boolean complete(){return matches>0&&extra==0&&invalid==0&&unlisted.isEmpty();}
    }
    static Result check(List<String> parts,String text){
        if(text==null||text.length()>MAX)throw new IllegalArgumentException();
        Result result=new Result();
        Map<String,Integer> counts=new HashMap<>();
        for(String line:text.split("\\r?\\n")){
            if(line.trim().isEmpty())continue;
            String digest=FileIntegrity.expected(line);
            if(digest==null){
                String[] pair=FileIntegrity.checksumLine(line);
                if(pair!=null)digest=pair[0];
            }
            if(digest==null||digest.length()!=64){result.invalid++;continue;}
            counts.put(digest,counts.getOrDefault(digest,0)+1);result.extra++;
        }
        for(int i=0;i<parts.size();i++){
            String value=parts.get(i);
            int remaining=counts.getOrDefault(value,0);
            if(remaining>0){counts.put(value,remaining-1);result.matches++;result.extra--;}
            else result.unlisted.add(i);
        }
        return result;
    }
}
