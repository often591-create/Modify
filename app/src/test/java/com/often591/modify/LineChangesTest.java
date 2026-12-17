package com.often591.modify;
import org.junit.Test;
import static org.junit.Assert.*;
public class LineChangesTest {
    @Test public void comparesRepetitionsNotOrder(){
        LineChanges changes=new LineChanges(LineChanges.split("abc\r\nabc\r\nxyz\r\n"),LineChanges.split("xyz\nabc\nnew\nnew"));
        assertEquals(2,changes.added);assertEquals(1,changes.removed);
        assertEquals(2,changes.preview.size());
        assertNull(LineChanges.split(String.join("",java.util.Collections.nCopies(4001,"x\n"))));
    }
}
