package com.often591.modify;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class PackageDigestListTest {
    private final String a=String.join("",Collections.nCopies(64,"a"));
    private final String b=String.join("",Collections.nCopies(64,"b"));
    @Test public void hashMatchingRequiresEveryOccurrence(){
        List<String> parts=Arrays.asList(a,b,a);
        PackageDigestList.Result two=PackageDigestList.check(parts,b+"  base.apk\n"+a);
        assertFalse(two.complete());assertEquals(2,two.matches);
        assertEquals(Collections.singletonList(2),two.unlisted);
        assertTrue(PackageDigestList.check(parts,a.toUpperCase(Locale.ROOT)+"\r\n"+a+"\n"+b+" *other.apk").complete());
    }
    @Test public void extraOrMalformedChecksNeverSucceed(){
        PackageDigestList.Result result=PackageDigestList.check(Collections.singletonList(a),a+"\n"+b+"\n"+a+b);
        assertEquals(1,result.invalid);assertEquals(1,result.extra);assertFalse(result.complete());
        assertFalse(PackageDigestList.check(Collections.emptyList(),"").complete());
        assertThrows(IllegalArgumentException.class,()->PackageDigestList.check(Collections.singletonList(a),new String(new char[65537])));
    }
}
