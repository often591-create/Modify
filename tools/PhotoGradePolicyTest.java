package com.often591.modify;

public final class PhotoGradePolicyTest {
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] args) {
        check(PhotoGradePolicy.sample(100,100)==1);
        check(PhotoGradePolicy.sample(4000,3000)==4);
        check(PhotoGradePolicy.sample(2049,1)==2);
        check(PhotoGradePolicy.sample(2048,976)==1);
        check(PhotoGradePolicy.sample(2048,977)==2);
        for (int[] size : new int[][]{{0,1},{-1,1},{32769,1},{10001,10000}}) {
            try { PhotoGradePolicy.sample(size[0],size[1]); throw new AssertionError("accepted invalid size"); }
            catch (IllegalArgumentException expected) { }
        }
        int[][] expected = {{0,0},{7,0},{7,3},{0,3},{0,0},{3,0},{3,7},{0,7}};
        for (int o=1;o<=8;o++) {
            float[] m=PhotoGradePolicy.orientation(o,7,3);
            check(m[2]==expected[o-1][0] && m[5]==expected[o-1][1]);
            int outW=PhotoGradePolicy.swaps(o)?3:7, outH=PhotoGradePolicy.swaps(o)?7:3;
            for (int x : new int[]{0,7}) for (int y : new int[]{0,3}) {
                float xx=m[0]*x+m[1]*y+m[2], yy=m[3]*x+m[4]*y+m[5];
                check((xx==0||xx==outW) && (yy==0||yy==outH));
            }
            check(Math.abs(m[0]*m[4]-m[1]*m[3])==1);
        }
        System.out.println("PhotoGradePolicyTest passed");
    }
}
