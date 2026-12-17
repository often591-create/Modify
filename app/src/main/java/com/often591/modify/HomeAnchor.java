package com.often591.modify;

/** Position relative to a visible tool, independent of columns or tile height. */
final class HomeAnchor {
    private int score=Integer.MAX_VALUE;
    String tool;
    float fraction;
    void consider(String name,int top,int bottom,int height){
        if(height<=0||bottom<=0||top>=height||bottom<=top)return;
        // Prefer a fully visible card, then the nearest partially visible one.
        int distance=(top<0||bottom>height?height:0)+Math.abs(top);
        if(distance>=score)return;
        score=distance;tool=name;fraction=top/(float)height;
    }
    static int target(int toolTop,int toolHeight,int viewport,float fraction,int fallback){
        if(toolTop<0||toolHeight<=0||viewport<=0||!Float.isFinite(fraction))return Math.max(0,fallback);
        int offset=Math.round(fraction*viewport);
        offset=Math.min(Math.max(0,viewport-Math.min(toolHeight,viewport)),Math.max(1-toolHeight,offset));
        return Math.max(0,toolTop-offset);
    }
    static int cursor(String text,int index){
        if(index<0||index>text.length())return text.length();
        if(index>0&&index<text.length()&&Character.isHighSurrogate(text.charAt(index-1))
                &&Character.isLowSurrogate(text.charAt(index)))return index-1;
        return index;
    }
}
