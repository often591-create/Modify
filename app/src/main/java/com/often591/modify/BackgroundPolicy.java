package com.often591.modify;

/** Package-level background transitions. Keep default origin separate from an explicit policy. */
final class BackgroundPolicy {
    static final String OP="RUN_ANY_IN_BACKGROUND";
    private BackgroundPolicy(){}
    static boolean desired(String mode){return "allow".equals(mode)||"ignore".equals(mode);}
    static AppOpPolicy.Observation parse(String raw){
        if(!BoundedCommandOutput.isComplete(raw)||raw.length()>200_000)return AppOpPolicy.UNKNOWN;
        String value=raw.trim();
        if("No operations.".equals(value)||"No operations".equals(value))
            return new AppOpPolicy.Observation(AppOpPolicy.Source.DEFAULT,null);
        // Some vendor builds wrap package-only output in this exact heading.
        if(value.startsWith("Package mode:\n"))value=value.substring("Package mode:\n".length()).trim();
        else if(value.startsWith("Package mode:\r\n"))value=value.substring("Package mode:\r\n".length()).trim();
        return AppOpPolicy.single(value,OP);
    }
    static String inverse(AppOpPolicy.Observation current){
        if(current==null)return null;
        if(current.source==AppOpPolicy.Source.DEFAULT)return "default";
        return current.source==AppOpPolicy.Source.PACKAGE?current.mode:null;
    }
    static boolean effective(AppOpPolicy.Observation observation,String mode){
        return observation!=null&&desired(mode)&&mode.equals(observation.mode)
                &&(observation.source==AppOpPolicy.Source.PACKAGE||observation.source==AppOpPolicy.Source.DEFAULT);
    }
    static boolean canChange(AppOpPolicy.Observation before,String mode){
        return desired(mode)&&inverse(before)!=null&&!effective(before,mode);
    }
    /** Default reset is source-verified even when an older OEM omits its effective value. */
    static boolean exact(AppOpPolicy.Observation observation,String inverse){
        return observation!=null&&inverse!=null&&observation.confirms(inverse);
    }
    enum Restore { ALREADY, APPLY, REFUSE }
    static Restore restore(AppOpPolicy.Observation current,String previous,String applied){
        if(!desired(applied)||previous==null||applied.equals(previous))return Restore.REFUSE;
        if(exact(current,previous))return Restore.ALREADY;
        return effective(current,applied)?Restore.APPLY:Restore.REFUSE;
    }
}
