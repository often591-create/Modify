package com.often591.modify;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class LabBook {
    static final int LIMIT=16;
    static final class Entry {
        final File file;
        final String name;
        final LabRun data;
        Entry(File f,String n,LabRun d){file=f;name=n;data=d;}
    }
    private static Entry read(File f)throws IOException{
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(f)))){
            String name=in.readUTF();
            if(name.isEmpty()||name.length()>100)throw new IOException();
            return new Entry(f,name,LabCsv.read(in));
        }
    }
    static synchronized List<Entry> load(File dir)throws IOException{
        if(!dir.exists()&&!dir.mkdirs())throw new IOException();
        File[] files=dir.listFiles((parent,n)->n.endsWith(".run"));
        if(files==null||files.length>LIMIT)throw new IOException();
        Arrays.sort(files,Comparator.comparingLong(File::lastModified).reversed());
        List<Entry> entries=new ArrayList<>();
        for(File file:files){
            try{entries.add(read(file));}
            catch(IOException error){entries.add(new Entry(file,file.getName(),null));}
        }
        return entries;
    }
    static synchronized void save(File dir,String name,LabRun data)throws IOException{
        name=name.trim();
        if(name.isEmpty()||name.length()>100||load(dir).size()>=LIMIT)throw new IOException();
        File temp=File.createTempFile("session",".tmp",dir);
        try{
            try(FileOutputStream file=new FileOutputStream(temp);DataOutputStream out=new DataOutputStream(file)){
                out.writeUTF(name);
                out.write(data.csv().getBytes(StandardCharsets.UTF_8));
                file.getFD().sync();
            }
            read(temp);
            if(!temp.renameTo(new File(dir,UUID.randomUUID()+".run")))throw new IOException();
        }finally{if(temp.exists()&&!temp.delete())throw new IOException();}
    }
    static synchronized void remove(Entry entry)throws IOException{
        if(!entry.file.delete())throw new IOException();
    }
}
