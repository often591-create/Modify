package com.often591.modify;
import org.junit.Test;
import static org.junit.Assert.*;

public class ChecksumListTest {
    private final String sha=String.format(java.util.Locale.ROOT,"%064x",42);
    private final String other=String.format(java.util.Locale.ROOT,"%064x",45);
    private final String longer=String.format(java.util.Locale.ROOT,"%0128x",52);
    private final FileIntegrity.Result file=new FileIntegrity.Result(10,sha,longer);

    @Test public void laterConflictInvalidatesEveryMatchingCopy(){
        FileIntegrity.Review r=FileIntegrity.review(file,sha+"  a\n"+sha.toUpperCase(java.util.Locale.ROOT)+" *a\n"+other+"  a");
        assertTrue(r.matches.isEmpty());
        assertEquals(3,r.conflicts);
        assertEquals(1,r.duplicates);
        assertTrue(r.rows.get(1).duplicate);
        assertTrue(r.rows.get(0).conflict);
        assertFalse(r.rows.get(2).equal);
    }
    @Test public void namesAndAlgorithmsStayDistinct(){
        FileIntegrity.Review r=FileIntegrity.review(file,"\ufeff"+sha+"  a\n"+longer+" *a\n"+other+"  A\n"+other+"  ./a");
        assertEquals(2,r.matches.size());
        assertEquals(0,r.conflicts);
        assertEquals(0,r.duplicates);
    }
    @Test public void invalidRowsKeepOriginalLineNumbersWithoutEchoingText(){
        FileIntegrity.Review r=FileIntegrity.review(file,"\n"+sha+"  a\u202Eexe\r\n\n"+other+"  other");
        assertEquals(1,r.invalid);
        assertEquals(2,r.rows.get(0).number);
        assertNull(r.rows.get(0).name);
        assertEquals(4,r.rows.get(1).number);
        assertTrue(r.matches.isEmpty());
    }
    @Test public void refusesOversizedUtf8EvenWhenCharacterCountIsSmall(){
        assertNull(FileIntegrity.review(file,new String(new char[90000]).replace('\0','文')));
    }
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
