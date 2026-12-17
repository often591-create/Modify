package com.often591.modify;
import static org.junit.Assert.*;
import org.junit.Test;
public class PermissionIntersectionTest {
    @Test public void missingIsNotDeniedAndAnyIsNotAll(){
        AccessPolicy.Row row=new AccessPolicy.Row("test.app","A",10011,33,false,1,2,7,3,1);
        assertTrue(PermissionIntersection.matches(row,3,0,false));
        assertFalse(PermissionIntersection.matches(row,3,0,true));
        assertTrue(PermissionIntersection.matches(row,7,1,true));
        assertTrue(PermissionIntersection.matches(row,2,2,true));
        assertFalse(PermissionIntersection.matches(row,4,2,false));
        assertTrue(PermissionIntersection.matches(row,4,3,true));
        assertFalse(PermissionIntersection.matches(row,8,3,false));
        assertFalse(PermissionIntersection.matches(row,0,1,true));
        for(int i=0;i<4;i++)assertEquals(3-i,PermissionIntersection.state(row,i));
    }
}
