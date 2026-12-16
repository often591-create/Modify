package com.often591.modify;
public final class SystemUndoPolicyTest{
    private static int n;
    static void check(boolean ok){if(!ok)throw new AssertionError("system case "+n);n++;}
    static SystemUndoPolicy.State state(String id,boolean installed,int enabled){return new SystemUndoPolicy.State(id,installed,enabled);}
    public static void main(String[] args)throws Exception{
        String pkg="com.example.system",a="a".repeat(64),b="b".repeat(64);
        String id=SystemUndoPolicy.fingerprint(pkg,10076,17,1234,"/system/app/base.apk",new String[]{"z","a"},new String[]{a,b});
        check(id.equals(SystemUndoPolicy.fingerprint(pkg,10076,17,1234,"/system/app/base.apk",new String[]{"a","z"},new String[]{b,a})));
        check(!id.equals(SystemUndoPolicy.fingerprint(pkg,10077,17,1234,"/system/app/base.apk",new String[]{"z","a"},new String[]{a,b})));
        check(!id.equals(SystemUndoPolicy.fingerprint(pkg,10076,18,1234,"/system/app/base.apk",new String[]{"z","a"},new String[]{a,b})));
        check(!id.equals(SystemUndoPolicy.fingerprint(pkg,10076,17,1235,"/system/app/base.apk",new String[]{"z","a"},new String[]{a,b})));
        check(!id.equals(SystemUndoPolicy.fingerprint(pkg,10076,17,1234,"/system/app/other.apk",new String[]{"z","a"},new String[]{a,b})));
        check(!id.equals(SystemUndoPolicy.fingerprint(pkg,10076,17,1234,"/system/app/base.apk",new String[]{"z"},new String[]{a,b})));
        check(!id.equals(SystemUndoPolicy.fingerprint(pkg,10076,17,1234,"/system/app/base.apk",new String[]{"z","a"},new String[]{a})));
        try{SystemUndoPolicy.fingerprint(pkg,10076,17,0,"/system/app/base.apk",new String[0],new String[]{a});throw new AssertionError("accepted unknown build");}catch(IllegalArgumentException expected){n++;}
        try{SystemUndoPolicy.fingerprint(pkg,10076,17,1234,"/system/app/base.apk",new String[0],new String[0]);throw new AssertionError("accepted unsigned");}catch(IllegalArgumentException expected){n++;}
        SystemUndoPolicy.State absent=state(id,false,-1);
        String[][] remove={{"pm","uninstall","-k","--user","0",pkg}};
        check(SystemUndoPolicy.commands(pkg,absent,remove));
        check(!SystemUndoPolicy.commands("com.other.app",absent,remove));
        for(int old=0;old<=4;old++){
            SystemUndoPolicy.State original=state(id,true,old);
            String[][] commands={{"cmd","package","install-existing","--user","0",pkg},{"pm",SystemUndoPolicy.enabledCommand(old),"--user","0",pkg}};
            check(SystemUndoPolicy.commands(pkg,original,commands));
            check(!SystemUndoPolicy.commands(pkg,absent,commands));
            check(!SystemUndoPolicy.commands(pkg,original,new String[][]{commands[0]}));
            check(SystemUndoPolicy.decide(original,absent,0,-1,-1)==SystemUndoPolicy.Decision.APPLY);
            check(SystemUndoPolicy.decide(original,original,0,-1,-1)==SystemUndoPolicy.Decision.COMPLETE);
            check(SystemUndoPolicy.decide(original,absent,1,-1,0)==SystemUndoPolicy.Decision.REFUSE);
            check(SystemUndoPolicy.decide(absent,original,0,old,-1)==SystemUndoPolicy.Decision.APPLY);
            check(SystemUndoPolicy.decide(absent,original,0,-1,-1)==SystemUndoPolicy.Decision.REFUSE);
            check(SystemUndoPolicy.decide(absent,original,1,old,-1)==SystemUndoPolicy.Decision.REFUSE);
            check(SystemUndoPolicy.decide(original,state(b,false,-1),0,-1,-1)==SystemUndoPolicy.Decision.REFUSE);
            for(int current=0;current<=4;current++){
                SystemUndoPolicy.State installed=state(id,true,current);
                check(SystemUndoPolicy.decide(original,installed,0,-1,-1)==(old==current?SystemUndoPolicy.Decision.COMPLETE:SystemUndoPolicy.Decision.REFUSE));
                check(SystemUndoPolicy.decide(original,installed,1,-1,current)==(old==current?SystemUndoPolicy.Decision.COMPLETE:SystemUndoPolicy.Decision.APPLY));
                check(SystemUndoPolicy.decide(original,installed,1,-1,(current+1)%5)==(old==current?SystemUndoPolicy.Decision.COMPLETE:SystemUndoPolicy.Decision.REFUSE));
                check(SystemUndoPolicy.decide(absent,installed,0,old,-1)==(old==current?SystemUndoPolicy.Decision.APPLY:SystemUndoPolicy.Decision.REFUSE));
            }
        }
        check(SystemUndoPolicy.decide(absent,absent,0,-1,-1)==SystemUndoPolicy.Decision.COMPLETE);
        check(SystemUndoPolicy.decide(absent,absent,-1,-1,-1)==SystemUndoPolicy.Decision.REFUSE);
        System.out.println("SystemUndoPolicy: "+n+" identity, command and recovery checks passed");
    }
}
