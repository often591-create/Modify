package com.often591.modify;
public final class AppOpPolicyTest {
    private static int count;
    private static void check(boolean v){if(!v)throw new AssertionError("case "+count);count++;}
    public static void main(String[] args){
        String op="PLAY_AUDIO";
        AppOpPolicy.Observation implicit=AppOpPolicy.single("No operations.\r\nDefault mode: allow",op);
        check(implicit.source==AppOpPolicy.Source.DEFAULT&&implicit.canRestrict());
        check("default".equals(implicit.inverse()));
        check(implicit.confirms("default")&&!implicit.confirms("allow"));
        AppOpPolicy.Observation explicit=AppOpPolicy.single("PLAY_AUDIO: allow; time=+1s",op);
        check(explicit.canRestrict()&&"allow".equals(explicit.inverse())&&explicit.confirms("allow"));
        check(!explicit.same(implicit));
        check(AppOpPolicy.single("PLAY_AUDIO: ignore",op).confirms("ignore"));
        check(AppOpPolicy.single("PLAY_AUDIO: default",op).confirms("default"));
        String[] rejected={null,"","No operations.","Uid mode: PLAY_AUDIO: allow","PLAY_AUDIO: allow\nUid mode: PLAY_AUDIO: allow",
            "PLAY_AUDIO: allow\nPLAY_AUDIO: allow","PLAY_AUDIO: allow; PLAY_AUDIO: deny","PLAY_AUDIO: allow\nError: stale",
            "PLAY_AUDIO: allow\nOther line","PLAY_AUDIO: allow\n[输出已截断]","PLAY_AUDIO: ask","PLAY_AUDIO: allow\rPermission Denial: no"};
        for(String raw:rejected)check(AppOpPolicy.single(raw,op).source==AppOpPolicy.Source.UNKNOWN);
        check(!AppOpPolicy.single("PLAY_AUDIO: foreground",op).canRestrict());
        check(!AppOpPolicy.single("READ_SMS: allow","READ_SMS").canRestrict());
        for(String item:AppOpPolicy.RESTRICTABLE){
            check(AppOpPolicy.supported(item));
            check(AppOpPolicy.single(item+": allow",item).canRestrict());
        }
        check(!AppOpPolicy.available("MANAGE_EXTERNAL_STORAGE",29)&&AppOpPolicy.available("MANAGE_EXTERNAL_STORAGE",30));
        check(!AppOpPolicy.available("SCHEDULE_EXACT_ALARM",30)&&AppOpPolicy.available("SCHEDULE_EXACT_ALARM",31));
        AppOpPolicy.Inventory result=AppOpPolicy.inventory("Uid mode: CAMERA: ignore\nCAMERA: allow; time=+1s\nRECORD_AUDIO: foreground\nNEW_FUTURE_OP: deny");
        check(result.complete&&result.entries.size()==3);
        check("ignore".equals(result.entries.get("CAMERA").uid)&&"allow".equals(result.entries.get("CAMERA").pkg));
        check("deny".equals(result.entries.get("NEW_FUTURE_OP").pkg));
        check(!AppOpPolicy.inventory("CAMERA: allow\nCAMERA: allow").complete);
        check(!AppOpPolicy.inventory("CAMERA: allow\nInvalid line").complete);
        check(!AppOpPolicy.inventory("CAMERA: allow\nError: invalid").complete);
        check(AppOpPolicy.inventory("No operations.").complete);
        check(!AppOpPolicy.inventory("").complete);
        System.out.println("AppOpPolicy: "+count+" checks passed");
    }
}
