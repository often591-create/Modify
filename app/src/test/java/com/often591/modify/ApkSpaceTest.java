package com.often591.modify;
import java.io.*;
import java.util.zip.*;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
public class ApkSpaceTest {
    @Rule public TemporaryFolder dir=new TemporaryFolder();
    private File sample()throws Exception{
        File f=dir.newFile();
        try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(f))){
            for(String name:new String[]{"classes.dex","classes2.dex","assets/classes.dex","lib/arm64-v8a/libx.so","resources.arsc","AndroidManifest.xml"}){
                out.putNextEntry(new ZipEntry(name));out.write(new byte[16]);out.closeEntry();
            }
            for(int i=0;i<110;i++){
                out.putNextEntry(new ZipEntry("res/"+i));out.write(i);out.closeEntry();
            }
        }
        return f;
    }
    @Test public void splitSizesAndBoundedList()throws Exception{
        ApkSpace data=new ApkSpace();File file=sample();
        data.inspect(file,"base");data.inspect(file,"config");
        assertEquals(file.length()*2,data.bytes);assertEquals(232,data.total.count);
        assertEquals(4,data.groups[0].count);assertEquals(2,data.groups[3].count);
        assertEquals(32,data.abi.get("arm64-v8a").raw);assertEquals(100,data.largest().size());
        assertTrue(data.total.packed<data.bytes);
        for(int i=1;i<100;i++)assertTrue(data.largest().get(i-1).packed>=data.largest().get(i).packed);
    }
    @Test(expected=IOException.class) public void rejectEmpty()throws Exception{
        new ApkSpace().inspect(dir.newFile(),"base");
    }
}
