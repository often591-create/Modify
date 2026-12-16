package com.often591.modify;
public class AppTargetPolicyTest {
    static int count;
    static void check(boolean b){if(!b)throw new AssertionError("case "+count);count++;}
    static AppTargetPolicy.Target app(String pkg,int uid,long first,long update,long version,boolean installed,boolean system,boolean enabled){
        return new AppTargetPolicy.Target(pkg,uid,first,update,version,installed,system,enabled);
    }
    public static void main(String[] args){
        String p="com.example.app";
        AppTargetPolicy.Target a=app(p,11000,10,12,3,true,false,true);
        check(a.sameReviewedState(app(p,11000,10,12,3,true,false,true)));
        check(!a.sameReviewedState(app(p,11000,11,12,3,true,false,true))); // reinstall with reused UID/version
        check(!a.sameReviewedState(app(p,11000,10,13,3,true,false,true))); // replacement at same version
        check(!a.sameReviewedState(app(p,11000,10,12,4,true,false,true)));
        check(!a.sameReviewedState(app(p,11001,10,12,3,true,false,true)));
        check(!a.sameReviewedState(app(p+".other",11000,10,12,3,true,false,true)));
        check(!a.sameReviewedState(app(p,11000,10,12,3,true,true,true)));
        check(!a.sameReviewedState(app(p,11000,10,12,3,false,false,true)));
        check(!a.sameReviewedState(app(p,11000,10,12,3,true,false,false)));
        check(!a.sameReviewedState(null));
        check(!app(p,11000,0,0,3,true,false,true).confirmedIdentity());
        check(app(p,11000,0,12,3,false,true,true).confirmedIdentity());
        check(!app(p,11000,0,0,3,false,true,true).confirmedIdentity());
        System.out.println("AppTargetPolicy: "+count+" checks passed");
    }
}
