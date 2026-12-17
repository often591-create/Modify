package com.often591.modify;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.often591.modify.AccessPolicy.Delta.*;

public class PermissionDriftTest {
    private AccessPolicy.Row row(long first,long known,long granted){
        return new AccessPolicy.Row("org.demo.app","app",10003,33,false,first,100,7,known,granted);
    }
    @Test public void separatesUnknownFromGrantAndRevoke(){
        PermissionDrift drift=new PermissionDrift();
        drift.add(row(1,7,1),row(1,3,2),true,-1);
        assertEquals(3,drift.groups.size());
        assertEquals(1,(int)drift.groups.get(GRANTED).get(0).indices.get(0));
        assertEquals(0,(int)drift.groups.get(REVOKED).get(0).indices.get(0));
        assertEquals(2,(int)drift.groups.get(UNKNOWN).get(0).indices.get(0));
    }
    @Test public void respectsScopeAndCountsReinstallOnce(){
        PermissionDrift drift=new PermissionDrift();
        drift.add(null,row(2,7,7),false,-1);
        assertTrue(drift.groups.isEmpty());
        drift.add(row(1,7,0),row(2,7,7),true,-1);
        assertEquals(1,drift.groups.size());
        assertEquals(1,drift.groups.get(REPLACED).size());
        assertEquals(3,drift.groups.get(REPLACED).get(0).indices.size());
        drift.add(row(1,7,7),null,true,1);
        assertEquals(1,drift.groups.get(NOT_VISIBLE).get(0).indices.size());
    }
}
