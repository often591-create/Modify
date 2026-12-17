package com.often591.modify;

import org.junit.Test;
import static org.junit.Assert.*;

public class HomeAnchorTest {
    @Test public void prefersFirstCompleteRowEvenIfCatalogOrderDiffers(){
        HomeAnchor a=new HomeAnchor();
        a.consider("offscreen",-121,-1,500);
        a.consider("clipped",-20,80,500);
        a.consider("last",240,340,500);
        a.consider("left",100,200,500);
        a.consider("right",100,200,500);
        assertEquals("left",a.tool);
        assertEquals(0.2f,a.fraction,0.0001f);
        assertEquals(720,HomeAnchor.target(800,120,400,a.fraction,10));
    }
    @Test public void noAnchorAndNarrowLayoutsStayWithinBounds(){
        HomeAnchor a=new HomeAnchor();
        a.consider("hidden",100,120,100);
        assertNull(a.tool);
        assertEquals(75,HomeAnchor.target(-1,0,0,0,75));
        assertEquals(0,HomeAnchor.target(10,20,100,0.7f,50));
        assertEquals(400,HomeAnchor.target(400,500,100,0.7f,50));
        assertEquals(320,HomeAnchor.target(400,20,100,0.95f,50));
        assertEquals(419,HomeAnchor.target(400,20,100,-0.9f,50));
    }
    @Test public void cursorNeverSplitsASupplementaryCharacter(){
        String text="a𠮷字";
        assertEquals(1,HomeAnchor.cursor(text,2));
        assertEquals(3,HomeAnchor.cursor(text,3));
        assertEquals(4,HomeAnchor.cursor(text,-1));
        assertEquals(4,HomeAnchor.cursor(text,9));
    }
}
