package com.often591.modify;
public class AppMemoryTimelineTest{
    static int checks;static void check(boolean b){if(!b)throw new AssertionError("case "+checks);checks++;}
    public static void main(String[] args){
        AppMemoryTimeline t=new AppMemoryTimeline();
        check(t.summary().points==0&&t.summary().valid==0&&Double.isNaN(t.summary().mean));
        check(t.add(100,100));check(t.add(200,-1));check(t.add(300,200));
        check(t.summary().points==3&&t.summary().valid==2&&t.summary().min==100&&t.summary().max==200&&t.summary().mean==150);
        check(!t.add(300,999));check(!t.add(299,999));check(!t.add(400,-2));
        check(t.points().get(1).pssKib==-1&&!t.points().get(1).valid());
        t.clear();check(t.summary().points==0);
        for(int i=0;i<200;i++)check(t.add(i,i));
        check(t.summary().points==AppMemoryTimeline.LIMIT&&t.points().get(0).at==140);
        check(t.summary().min==140&&t.summary().max==199&&t.summary().mean==169.5);
        t.clear();check(t.add(1,-1));check(t.summary().valid==0&&t.summary().min==-1);
        System.out.println("AppMemoryTimeline: "+checks+" checks passed");
    }
}
