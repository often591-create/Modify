package com.often591.modify;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;

/** A bounded SHA256SUMS subset. Names are literal keys, never paths to open. */
final class BenchManifest {
    static final int MAX_TEXT=16384;
    enum Status { MATCH, CHANGED, UNLISTED, UNKNOWN, AMBIGUOUS }
    static final class Review {
        final Status[] rows;
        int matches;
        final Set<String> missing;
        Review(int size,Set<String> names){
            rows=new Status[size];missing=new java.util.LinkedHashSet<>(names);
        }
        boolean exact(){return matches>0&&matches==rows.length&&missing.isEmpty();}
    }
    private final Map<String,String> expected;
    private BenchManifest(Map<String,String> expected){this.expected=expected;}
    static String encode(List<String> names,List<FileIntegrity.Result> readings){
        if(names.size()!=readings.size())return null;
        StringBuilder text=new StringBuilder();
        for(int i=0;i<names.size();i++){
            if(names.get(i)==null||readings.get(i)==null)return null;
            text.append(readings.get(i).sha256).append("  ").append(names.get(i)).append('\n');
        }
        String value=text.toString();
        BenchManifest parsed=parse(value);
        return parsed!=null&&parsed.review(names,readings).exact()?value:null;
    }
    static String read(java.io.InputStream in)throws java.io.IOException{
        if(in==null)throw new java.io.IOException();
        java.io.Reader reader=new java.io.InputStreamReader(in,java.nio.charset.StandardCharsets.UTF_8.newDecoder());
        char[] data=new char[MAX_TEXT+1];int used=0;
        while(used<data.length){
            int n=reader.read(data,used,data.length-used);
            if(n<0)break;
            if(n==0)throw new java.io.IOException();
            used+=n;
        }
        return used>MAX_TEXT?null:new String(data,0,used);
    }
    static BenchManifest parse(String input){
        if(input==null||input.length()>MAX_TEXT)return null;
        Map<String,String> entries=new LinkedHashMap<>();
        if(input.startsWith("\ufeff"))input=input.substring(1);
        for(String line:input.split("\\r?\\n")){
            if(line.isEmpty())continue;
            if(line.length()<67||line.charAt(64)!=' '||(line.charAt(65)!=' '&&line.charAt(65)!='*'))return null;
            String digest=line.substring(0,64),name=line.substring(66);
            if(!digest.matches("[0-9a-fA-F]{64}")||!name.equals(BenchPolicy.clean(name))||
                    name.equals(".")||name.equals("..")||entries.containsKey(name))return null;
            entries.put(name,digest.toLowerCase(Locale.ROOT));
            if(entries.size()>32)return null;
        }
        return entries.isEmpty()?null:new BenchManifest(entries);
    }
    Review review(List<String> names,List<FileIntegrity.Result> readings){
        if(names.size()!=readings.size())throw new IllegalArgumentException();
        Review review=new Review(names.size(),expected.keySet());
        Set<String> seen=new HashSet<>(),repeated=new HashSet<>();
        for(String n:names)if(!seen.add(n))repeated.add(n);
        for(int i=0;i<names.size();i++){
            String name=names.get(i);
            FileIntegrity.Result r=readings.get(i);
            if(name==null||name.isEmpty()){review.rows[i]=Status.UNKNOWN;continue;}
            review.missing.remove(name);
            if(repeated.contains(name))review.rows[i]=Status.AMBIGUOUS;
            else if(r==null)review.rows[i]=Status.UNKNOWN;
            else if(!expected.containsKey(name))review.rows[i]=Status.UNLISTED;
            else if(!expected.get(name).equals(r.sha256))review.rows[i]=Status.CHANGED;
            else{review.rows[i]=Status.MATCH;review.matches++;}
        }
        return review;
    }
}
