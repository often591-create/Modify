package com.often591.modify;
import org.junit.Test;
import static org.junit.Assert.*;

public class ChecksumListTest {
    @Test public void countsOnlyExactMatches(){
        String a=String.format("%064d",1),b=String.format("%0128d",2);
        FileIntegrity.Result result=new FileIntegrity.Result(5,a,b);
        FileIntegrity.Review r=FileIntegrity.review(result,a+"  A\r\nbad\n"+b+" *B\n"+String.format("%064d",3)+"  C\n");
        assertEquals(3,r.valid);assertEquals(1,r.invalid);assertEquals(2,r.matches.size());
        StringBuilder s=new StringBuilder();
        for(int n=0;n<500;n++)s.append(a).append("  a\n");
        assertEquals(500,FileIntegrity.review(result,s.toString()).valid);
        assertNull(FileIntegrity.review(result,"\n"+s));
    }
}
