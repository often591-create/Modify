package com.often591.modify;
public final class BackgroundPolicyTest{
    private static int n;
    static void check(boolean ok){if(!ok)throw new AssertionError("background case "+n);n++;}
    public static void main(String[] args){
        String op=BackgroundPolicy.OP;
        AppOpPolicy.Observation platform=BackgroundPolicy.parse("No operations.\nDefault mode: allow");
        check(platform.source==AppOpPolicy.Source.DEFAULT);
        check("default".equals(BackgroundPolicy.inverse(platform)));
        check(BackgroundPolicy.canChange(platform,"ignore"));
        check(!BackgroundPolicy.canChange(platform,"allow"));
        check(BackgroundPolicy.exact(platform,"default"));
        check(!BackgroundPolicy.exact(platform,"allow"));
        AppOpPolicy.Observation bare=BackgroundPolicy.parse("No operations.");
        check("default".equals(BackgroundPolicy.inverse(bare)));
        check(BackgroundPolicy.canChange(bare,"ignore"));
        check(!BackgroundPolicy.effective(bare,"ignore"));
        check(BackgroundPolicy.exact(bare,"default"));
        for(String mode:new String[]{"allow","ignore","default","deny","foreground"}){
            AppOpPolicy.Observation explicit=BackgroundPolicy.parse(op+": "+mode);
            check(explicit.source==AppOpPolicy.Source.PACKAGE);
            check(mode.equals(BackgroundPolicy.inverse(explicit)));
            check(BackgroundPolicy.exact(explicit,mode));
            check(BackgroundPolicy.parse("Package mode:\r\n  "+op+": "+mode).same(explicit));
        }
        AppOpPolicy.Observation restricted=BackgroundPolicy.parse(op+": ignore");
        AppOpPolicy.Observation changed=BackgroundPolicy.parse(op+": deny");
        check(BackgroundPolicy.restore(restricted,"default","ignore")==BackgroundPolicy.Restore.APPLY);
        check(BackgroundPolicy.restore(platform,"default","ignore")==BackgroundPolicy.Restore.ALREADY);
        check(BackgroundPolicy.restore(changed,"default","ignore")==BackgroundPolicy.Restore.REFUSE);
        check(BackgroundPolicy.restore(platform,"ignore","allow")==BackgroundPolicy.Restore.APPLY);
        check(BackgroundPolicy.restore(restricted,"ignore","allow")==BackgroundPolicy.Restore.ALREADY);
        check(BackgroundPolicy.restore(restricted,"ignore","ignore")==BackgroundPolicy.Restore.REFUSE);
        String[] bad={null,"","Uid mode: "+op+": allow","Uid mode:\n"+op+": allow",op+": allow\n"+op+": ignore",
            "Package mode:\n"+op+": ignore\nUid mode: "+op+": allow",op+": allow; "+op+": deny",
            op+": allow\n[输出已截断]","No operations.\nDefault mode: unknown","SecurityException","No operations.\nError: failed"};
        for(String raw:bad){
            AppOpPolicy.Observation invalid=BackgroundPolicy.parse(raw);
            check(invalid.source==AppOpPolicy.Source.UNKNOWN);
            check(!BackgroundPolicy.canChange(invalid,"allow"));
            check(BackgroundPolicy.restore(invalid,"default","ignore")==BackgroundPolicy.Restore.REFUSE);
        }
        System.out.println("BackgroundPolicy: "+n+" scope, provenance and undo checks passed");
    }
}
