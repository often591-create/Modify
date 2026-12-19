package com.often591.modify;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Stable order is part of the local baseline format. Append new names only. */
final class AccessPolicy {
    private AccessPolicy(){}
    private static final Pattern LABEL=Pattern.compile("[\\p{Cntrl}\\p{Cf}\\p{Zl}\\p{Zp}]");
    private static final Pattern PACKAGE=Pattern.compile("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)*");
    static final String[] NAMES={
        "CAMERA","RECORD_AUDIO","ACCESS_FINE_LOCATION","ACCESS_COARSE_LOCATION",
        "ACCESS_BACKGROUND_LOCATION","READ_CONTACTS","WRITE_CONTACTS","READ_CALENDAR",
        "WRITE_CALENDAR","POST_NOTIFICATIONS","READ_PHONE_STATE","CALL_PHONE","READ_SMS",
        "SEND_SMS","READ_CALL_LOG","BLUETOOTH_CONNECT","BLUETOOTH_SCAN","NEARBY_WIFI_DEVICES",
        "READ_MEDIA_IMAGES","READ_MEDIA_VIDEO","READ_MEDIA_AUDIO","READ_EXTERNAL_STORAGE",
        "BODY_SENSORS","ACTIVITY_RECOGNITION","READ_MEDIA_VISUAL_USER_SELECTED"
    };
    static final int LIMIT=20;
    static String permission(int index){return "android.permission."+NAMES[index];}
    private static final java.util.Map<String,Integer> INDEX=new java.util.HashMap<>();
    static {
        for(int i=0;i<NAMES.length;i++)INDEX.put(permission(i),i);
    }
    static int index(String permission){
        Integer value=INDEX.get(permission);
        return value==null?-1:value;
    }
    // Location, media, role-bound and split permissions can have dependent grants.
    static boolean batch(String p){
        return "android.permission.CAMERA".equals(p)||"android.permission.RECORD_AUDIO".equals(p)
                ||"android.permission.READ_CONTACTS".equals(p)||"android.permission.READ_CALENDAR".equals(p)
                ||"android.permission.POST_NOTIFICATIONS".equals(p)||"android.permission.ACTIVITY_RECOGNITION".equals(p);
    }
    static final class Row {
        final String pkg,label;
        final long first,updated,declared,known,granted;
        final int uid,target;
        final boolean system;
        Row(String pkg,String label,int uid,int target,boolean system,long first,long updated,
                long declared,long known,long granted){
            if(!validPackage(pkg)||uid<0||first<0||(declared>>>NAMES.length)!=0
                    ||(known&~declared)!=0||(granted&~known)!=0)throw new IllegalArgumentException();
            this.pkg=pkg;this.label=label;this.uid=uid;this.target=target;this.system=system;
            this.first=first;this.updated=updated;this.declared=declared;this.known=known;this.granted=granted;
        }
        boolean sameInstall(Row other){
            return other!=null&&first>0&&first==other.first&&uid==other.uid&&pkg.equals(other.pkg);
        }
        boolean sameBuild(Row other){return sameInstall(other)&&updated==other.updated;}
        boolean has(int i){return i>=0&&i<NAMES.length&&(declared&(1L<<i))!=0;}
        boolean granted(int i){return has(i)&&(granted&(1L<<i))!=0;}
        boolean known(int i){return has(i)&&(known&(1L<<i))!=0;}
        boolean eligible(int i,String self){
            return granted(i)&&batch(permission(i))&&!system&&uid>=10000&&uid<100000&&first>0&&target>=23
                    &&!pkg.equals(self)&&!pkg.equals("moe.shizuku.privileged.api");
        }
        String encode(){
            return pkg+"|"+uid+"|"+first+"|"+target+"|"+(system?1:0)+"|"+declared+"|"+known+"|"+granted;
        }
        static Row decode(String raw){
            String[] fields=raw.split("\\|",-1);
            if(fields.length!=8||(!"1".equals(fields[4])&&!"0".equals(fields[4])))throw new IllegalArgumentException();
            return new Row(fields[0],fields[0],Integer.parseInt(fields[1]),Integer.parseInt(fields[3]),
                    fields[4].equals("1"),Long.parseLong(fields[2]),0,Long.parseLong(fields[5]),
                    Long.parseLong(fields[6]),Long.parseLong(fields[7]));
        }
    }
    static boolean validPackage(String pkg){
        return pkg!=null&&pkg.length()<=255&&PACKAGE.matcher(pkg).matches();
    }
    enum Delta { NONE, NEW, REPLACED, NOT_VISIBLE, DECLARED, REMOVED, GRANTED, REVOKED, UNKNOWN }
    static Delta delta(Row previous,Row current,int i,boolean tracking){
        if(!tracking)return Delta.NONE;
        if(current==null)return previous!=null&&previous.has(i)?Delta.NOT_VISIBLE:Delta.NONE;
        if(previous==null)return current.has(i)?Delta.NEW:Delta.NONE;
        if(!previous.has(i)&&!current.has(i))return Delta.NONE;
        if(!current.sameInstall(previous))return Delta.REPLACED;
        if(!previous.has(i))return Delta.DECLARED;
        if(!current.has(i))return Delta.REMOVED;
        if(current.known(i)!=previous.known(i))return Delta.UNKNOWN;
        if(current.granted(i)==previous.granted(i))return Delta.NONE;
        return current.granted(i)?Delta.GRANTED:Delta.REVOKED;
    }
    static List<Integer> changed(Row before,Row after,boolean tracking){
        List<Integer> out=new ArrayList<>();
        for(int i=0;i<NAMES.length;i++)if(delta(before,after,i,tracking)!=Delta.NONE)out.add(i);
        return out;
    }
    static String csv(Row previous,Row current,int i,boolean tracking){
        Row row=current==null?previous:current;
        if(row==null||!(row.has(i)||(previous!=null&&previous.has(i))))return "";
        String state=current==null?"not_visible":!current.has(i)?"not_declared":
                !current.known(i)?"unknown":current.granted(i)?"granted":"denied";
        return row.pkg+","+row.uid+","+row.target+","+(row.system?"system":"user")+","+permission(i)+","+state+","+
                delta(previous,current,i,tracking).name().toLowerCase(Locale.ROOT)+"\r\n";
    }
    static String cleanLabel(String s){return clean(s,120);}
    static String cleanDescription(String s){return clean(s,1024);}
    private static String clean(String s,int limit){
        if(s==null)return "";
        boolean cut=s.length()>limit;
        int end=Math.min(limit,s.length());
        if(cut&&Character.isHighSurrogate(s.charAt(end-1)))end--;
        String text=LABEL.matcher(s.substring(0,end)).replaceAll(" ").trim();
        return cut?text+"…":text;
    }

    enum Mode { ALLOW, FOREGROUND, IGNORE, DENY, DEFAULT, UNKNOWN }
    private static final Pattern MODE=Pattern.compile("^(allow|foreground|ignore|deny|default)(?:\\s*;.*)?$");
    /** Only display an unambiguous mode. An absent op is not proof of either access or denial. */
    static Mode mode(String dump,String op){
        if(!BoundedCommandOutput.isComplete(dump)||op==null||!op.matches("[A-Z][A-Z0-9_]{0,64}"))return Mode.UNKNOWN;
        Mode value=null;
        for(String line:dump.split("[\\r\\n]+")){
            String s=line.trim();
            String lower=s.toLowerCase(Locale.ROOT);
            if(lower.startsWith("error")||lower.startsWith("failed")||lower.startsWith("failure")
                    ||lower.contains("exception")||lower.startsWith("permission denial"))return Mode.UNKNOWN;
            if(s.startsWith("Uid mode:"))s=s.substring(9).trim();
            if(!s.startsWith(op+":"))continue;
            Matcher m=MODE.matcher(s.substring(op.length()+1).trim());
            if(!m.matches())return Mode.UNKNOWN;
            Mode next=Mode.valueOf(m.group(1).toUpperCase(Locale.ROOT));
            if(value!=null&&value!=next)return Mode.UNKNOWN;
            value=next;
        }
        return value==null?Mode.UNKNOWN:value;
    }
    static boolean distinctTargets(List<Row> rows,int permission,String self){
        if(rows==null||rows.isEmpty()||rows.size()>LIMIT)return false;
        Set<String> seen=new HashSet<>();
        for(Row row:rows)if(row==null||!row.eligible(permission,self)||!seen.add(row.pkg))return false;
        return true;
    }
}
