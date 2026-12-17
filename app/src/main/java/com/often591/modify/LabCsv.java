package com.often591.modify;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

final class LabCsv {
    private static final Pattern NUMBER=Pattern.compile("-?[0-9]{1,18}(?:\\.[0-9]{1,24})?(?:E[+-]?[0-9]{1,3})?");
    private static final double[] LOW={0,0,-50,1,-50000,-1500000,0,0,0};
    private static final double[] HIGH={100,100,150,30000,50000,1500000,4e16,4e16,6};
    static LabRun read(InputStream in)throws IOException{
        if(in==null)throw new IOException();
        Reader reader=new InputStreamReader(in,StandardCharsets.UTF_8.newDecoder());
        char[] buffer=new char[8192];StringBuilder text=new StringBuilder();
        int n;
        while((n=reader.read(buffer))!=-1){
            if(n==0||text.length()+n>1024*1024)throw new IOException();
            text.append(buffer,0,n);
        }
        if(text.length()==0||text.charAt(text.length()-1)!='\n')throw new IOException();
        String[] lines=text.toString().split("\\r?\\n",LabRun.LIMIT+3);
        if(lines.length<3||lines.length>LabRun.LIMIT+2||!LabRun.HEADER.equals(lines[0]))throw new IOException();
        LabRun run=null;
        try{
            for(int i=1;i<lines.length-1;i++){
                if(lines[i].length()>512)throw new IOException();
                String[] fields=lines[i].split(",",-1);
                if(fields.length!=LabRun.COLUMNS.length+6||Integer.parseInt(fields[0])!=lines.length-2)throw new IOException();
                long start=Long.parseLong(fields[1]),elapsed=Long.parseLong(fields[3]);
                int interval=Integer.parseInt(fields[2]);
                if(start<=0||start>253402300799999L||elapsed<0||elapsed>604800000L||
                    interval!=1000&&interval!=2000&&interval!=5000&&interval!=10000)throw new IOException();
                if(run==null)run=new LabRun(start,interval);
                if(start!=run.started||interval!=run.interval)throw new IOException();
                if(fields[4].equals("B")&&i!=1)run.phase=1;
                else if(!fields[4].equals("A")||run.phase!=0)throw new IOException();
                int source=fields[5].isEmpty()?0:fields[5].equals("proc")?1:fields[5].equals("cpuinfo")?2:-1;
                double[] values=new double[LabRun.COLUMNS.length];
                for(int k=0;k<values.length;k++){
                    String number=fields[k+6];
                    if(number.isEmpty()){values[k]=Double.NaN;continue;}
                    if(!NUMBER.matcher(number).matches())throw new IOException();
                    double value=Double.parseDouble(number);
                    if(!Double.isFinite(value)||value<LOW[k]||value>HIGH[k]||k==8&&value!=Math.rint(value))throw new IOException();
                    values[k]=value;
                }
                if(source<0||(source==0)!=Double.isNaN(values[0]))throw new IOException();
                run.append(new LabRun.Row(elapsed,run.phase,source,values));
            }
        }catch(IllegalArgumentException bad){throw new IOException(bad);}
        return run;
    }
}
