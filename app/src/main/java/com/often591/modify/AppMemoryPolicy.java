package com.often591.modify;

import java.util.*;
import java.util.regex.*;

/** Exact-package PSS observation; never treat missing, conflicting or truncated output as zero. */
final class AppMemoryPolicy {
    private AppMemoryPolicy(){}
    private static final Pattern HEADER=Pattern.compile("^\\*\\* MEMINFO in pid ([1-9][0-9]*) \\[([^]]+)] \\*\\*$");
    private static final Pattern SUMMARY=Pattern.compile("^TOTAL PSS:[ \\t]*([0-9]+)(?:[ \\t]+TOTAL RSS:[ \\t]*[0-9]+)?(?:[ \\t]+TOTAL SWAP (?:PSS|\\(KB\\)):[ \\t]*[0-9]+)?[ \\t]*$");
    private static final Pattern TABLE=Pattern.compile("^TOTAL[ \\t]+([0-9]+)(?:[ \\t]+[0-9]+){2,15}$");
    static final class Process {
        final int pid;final String name;final long pssKib;
        Process(int pid,String name,long pssKib){this.pid=pid;this.name=name;this.pssKib=pssKib;}
    }
    static final class Sample {
        final List<Process> processes;final long totalKib;final boolean noProcess;
        Sample(List<Process> processes,long totalKib,boolean noProcess){
            this.processes=Collections.unmodifiableList(new ArrayList<>(processes));this.totalKib=totalKib;this.noProcess=noProcess;
        }
    }
    private static final class Block {
        final int pid;final String name;final boolean target;Long summary,table;
        Block(int pid,String name,String pkg){this.pid=pid;this.name=name;target=name.equals(pkg)||name.startsWith(pkg+":");}
        long pss(){
            if(summary==null&&table==null)throw new IllegalArgumentException("missing PSS");
            if(summary!=null&&table!=null&&!summary.equals(table))throw new IllegalArgumentException("conflicting PSS");
            return summary!=null?summary:table;
        }
    }
    static Sample parse(String raw,String pkg){
        if(!AccessPolicy.validPackage(pkg)||!BoundedCommandOutput.isComplete(raw)||raw.length()>200_000)
            throw new IllegalArgumentException("incomplete memory sample");
        List<Process> rows=new ArrayList<>();Set<Integer> pids=new HashSet<>();
        Block active=null;boolean noProcess=false;long total=0;
        for(String s:raw.split("\\r\\n|\\n|\\r")){
            String line=s.trim(), lower=line.toLowerCase(Locale.ROOT);
            if(lower.startsWith("error")||lower.contains("securityexception")||lower.startsWith("permission denial")||lower.startsWith("failed"))
                throw new IllegalArgumentException("memory query failed");
            if(line.equals("No process found for: "+pkg)||line.equals("No process found for "+pkg)){noProcess=true;continue;}
            Matcher header=HEADER.matcher(line);
            if(line.startsWith("** MEMINFO")&&!header.matches())throw new IllegalArgumentException("unknown memory header");
            if(header.matches()){
                if(active!=null&&active.target){long pss=active.pss();total=Math.addExact(total,pss);rows.add(new Process(active.pid,active.name,pss));}
                int pid=Integer.parseInt(header.group(1));active=new Block(pid,header.group(2),pkg);
                if(active.target&&(!pids.add(pid)||pids.size()>128))throw new IllegalArgumentException("ambiguous process identity");
                continue;
            }
            if(active==null||!active.target)continue;
            Matcher a=SUMMARY.matcher(line), b=TABLE.matcher(line);
            if(a.matches()){
                if(active.summary!=null)throw new IllegalArgumentException("duplicate PSS summary");
                active.summary=Long.parseLong(a.group(1));
            }else if(b.matches()){
                if(active.table!=null)throw new IllegalArgumentException("duplicate PSS table");
                active.table=Long.parseLong(b.group(1));
            }else if(line.startsWith("TOTAL PSS:"))throw new IllegalArgumentException("unknown PSS summary");
        }
        if(active!=null&&active.target){long pss=active.pss();total=Math.addExact(total,pss);rows.add(new Process(active.pid,active.name,pss));}
        if(noProcess&&!rows.isEmpty()||!noProcess&&rows.isEmpty())throw new IllegalArgumentException("unconfirmed memory state");
        return new Sample(rows,total,noProcess);
    }
}
