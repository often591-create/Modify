package com.often591.modify;

import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** A per-user installation transition must keep the same underlying system APK identity. */
final class SystemUndoPolicy {
    private SystemUndoPolicy(){}
    static final class State {
        final String identity; final boolean installed; final int enabled;
        State(String identity,boolean installed,int enabled){
            if(!validIdentity(identity)||!(installed?validEnabled(enabled):enabled==-1))throw new IllegalArgumentException("Invalid system state");
            this.identity=identity;this.installed=installed;this.enabled=enabled;
        }
        boolean same(State other){return other!=null&&identity.equals(other.identity)&&installed==other.installed&&enabled==other.enabled;}
    }
    static boolean validIdentity(String value){return value!=null&&value.matches("[a-f0-9]{64}");}
    static boolean validEnabled(int value){return value>=0&&value<=4;}
    static String enabledCommand(int value){
        return validEnabled(value)?new String[]{"default-state","enable","disable","disable-user","disable-until-used"}[value]:null;
    }
    static String fingerprint(String pkg,int uid,long version,long updated,String codePath,String[] splits,String[] certs)throws Exception{
        if(!AccessPolicy.validPackage(pkg)||uid<0||version<0||updated<=0||codePath==null||codePath.isEmpty()
                ||splits==null||splits.length>256||certs==null||certs.length==0||certs.length>32)
            throw new IllegalArgumentException("Missing system APK identity");
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        add(digest,pkg);add(digest,Integer.toString(uid));add(digest,Long.toString(version));add(digest,Long.toString(updated));add(digest,codePath);
        String[] files=splits.clone(),signers=certs.clone();Arrays.sort(files);Arrays.sort(signers);
        add(digest,Integer.toString(files.length));for(String path:files){if(path.isEmpty())throw new IllegalArgumentException("Empty split");add(digest,path);}
        add(digest,Integer.toString(signers.length));for(String signer:signers){if(!validIdentity(signer))throw new IllegalArgumentException("Missing signer");add(digest,signer);}
        return hex(digest.digest());
    }
    private static void add(MessageDigest digest,String value){
        byte[] bytes=value.getBytes(StandardCharsets.UTF_8);
        if(bytes.length>8192)throw new IllegalArgumentException("Oversized APK identity");
        digest.update((byte)(bytes.length>>>24));digest.update((byte)(bytes.length>>>16));digest.update((byte)(bytes.length>>>8));digest.update((byte)bytes.length);digest.update(bytes);
    }
    static String hex(byte[] bytes){StringBuilder s=new StringBuilder(bytes.length*2);for(byte b:bytes){s.append(Character.forDigit((b>>>4)&15,16));s.append(Character.forDigit(b&15,16));}return s.toString();}
    static boolean commands(String pkg,State original,String[][] steps){
        if(!AccessPolicy.validPackage(pkg)||original==null||steps==null)return false;
        if(!original.installed)return steps.length==1&&Arrays.equals(steps[0],new String[]{"pm","uninstall","-k","--user","0",pkg});
        return steps.length==2&&Arrays.equals(steps[0],new String[]{"cmd","package","install-existing","--user","0",pkg})
                &&Arrays.equals(steps[1],new String[]{"pm",enabledCommand(original.enabled),"--user","0",pkg});
    }
    enum Decision { COMPLETE, APPLY, REFUSE }
    static Decision decide(State original,State current,int step,int appliedEnabled,int intermediateEnabled){
        if(original==null||current==null||!original.identity.equals(current.identity)||step<0||step>(original.installed?2:1))return Decision.REFUSE;
        if(original.same(current))return Decision.COMPLETE;
        if(!original.installed)return step==0&&current.installed&&validEnabled(appliedEnabled)&&current.enabled==appliedEnabled?Decision.APPLY:Decision.REFUSE;
        if(step==0)return !current.installed?Decision.APPLY:Decision.REFUSE;
        if(step==1)return current.installed&&validEnabled(intermediateEnabled)&&current.enabled==intermediateEnabled?Decision.APPLY:Decision.REFUSE;
        return Decision.REFUSE;
    }
}
