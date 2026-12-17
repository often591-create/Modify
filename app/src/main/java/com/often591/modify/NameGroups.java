package com.often591.modify;

import java.util.*;
import java.text.Normalizer;
final class NameGroups {
    static List<List<Integer>> conflicts(List<String> names){
        Map<String,List<Integer>> groups=new LinkedHashMap<>();
        for(int i=0;i<names.size();i++){
            String name=names.get(i);
            if(name==null||name.trim().isEmpty())continue;
            String normalized=Normalizer.normalize(name,Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
            groups.computeIfAbsent(normalized,k->new ArrayList<>()).add(i);
        }
        List<List<Integer>> result=new ArrayList<>();
        for(List<Integer> g:groups.values())if(g.size()>1)result.add(g);
        return result;
    }
    static int outcome(List<Integer> indices,List<FileIntegrity.Result> hashes){
        FileIntegrity.Result first=null;boolean missing=false;
        for(int index:indices){
            FileIntegrity.Result digest=hashes.get(index);
            if(digest==null){missing=true;continue;}
            if(first!=null&&!first.sameContent(digest))return 0;
            first=digest;
        }
        return missing||first==null?2:1;
    }
}
