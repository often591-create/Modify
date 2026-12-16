package com.often591.modify;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Arrays;
import static com.often591.modify.AccessPolicy.*;

public class AccessPolicyTest {
    static int checks;
    static void check(boolean yes){if(!yes)throw new AssertionError("check "+checks);checks++;}
    static void refuse(Runnable action){
        try{action.run();throw new AssertionError("not rejected "+checks);}
        catch(IllegalArgumentException expected){checks++;}
    }
    static Row sample(String pkg,long first,long declared,long known,long granted){
        return new Row(pkg,"=HYPERLINK",11000,35,false,first,9,declared,known,granted);
    }
    public static void main(String[] cli){
        String self="org.test.owner",pkg="com.example.test";
        int enabled=0;
        for(int i=0;i<NAMES.length;i++){
            check(i==index(permission(i)));
            if(batch(permission(i)))enabled++;
        }
        check(enabled==6&&NAMES.length==25);
        check(!batch("android.permission.ACCESS_BACKGROUND_LOCATION")&&!batch("TEST"));
        check(index("bad.permission.CAMERA")==-1);
        Row on=sample(pkg,5,3,3,1), off=sample(pkg,5,3,3,0), unknown=sample(pkg,5,3,2,0);
        Row old=Row.decode(on.encode());
        check(old.sameInstall(on)&&!old.sameBuild(on));
        check(old.granted(0)&&!old.granted(1)&&!on.granted(-1)&&!on.granted(65));
        check(old.encode().equals(on.encode()));
        check(delta(on,off,0,true)==Delta.REVOKED);
        check(delta(on,off,0,false)==Delta.NONE);
        check(delta(off,on,0,true)==Delta.GRANTED);
        check(delta(on,on,1,true)==Delta.NONE);
        check(delta(on,null,0,true)==Delta.NOT_VISIBLE);
        check(delta(null,off,0,true)==Delta.NEW);
        check(delta(on,unknown,0,true)==Delta.UNKNOWN);
        check(delta(off,unknown,0,true)==Delta.UNKNOWN);
        check(delta(unknown,off,0,true)==Delta.UNKNOWN);
        check(delta(on,sample(pkg,9,3,3,0),0,true)==Delta.REPLACED);
        check(delta(on,sample(pkg,5,2,2,0),0,true)==Delta.REMOVED);
        check(delta(sample(pkg,5,2,2,0),on,0,true)==Delta.DECLARED);
        check(changed(on,off,true).equals(Collections.singletonList(0)));
        check(csv(on,off,0,true).equals(pkg+",11000,35,user,android.permission.CAMERA,denied,revoked\r\n"));
        check(csv(on,null,1,true).contains("not_visible"));
        check(csv(on,unknown,0,true).contains("unknown,unknown"));
        check(!csv(null,on,0,false).contains("HYPERLINK"));
        check(cleanLabel("a\n\u202ebb").equals("a  bb"));
        refuse(()->sample("=bad",1,1,1,0));
        refuse(()->sample(pkg,1,1,0,1));
        refuse(()->sample(pkg,1,1,2,0));
        refuse(()->sample(pkg,1,-1,1,1));
        refuse(()->Row.decode("bad|junk"));
        refuse(()->Row.decode("a|11000|5|35|2|1|1|0"));
        check(!on.eligible(0,pkg)&&on.eligible(0,self)&&!on.eligible(1,self));
        check(!new Row(pkg,pkg,11000,35,true,2,3,1,1,1).eligible(0,self));
        check(!sample("moe.shizuku.privileged.api",1,1,1,1).eligible(0,self));
        check(!sample(pkg,1,4,4,4).eligible(2,self));
        check(!distinctTargets(Arrays.asList(on,old),0,self));
        check(!distinctTargets(Collections.emptyList(),0,self));
        ArrayList<Row> rows=new ArrayList<>();
        for(int i=0;i<LIMIT;i++)rows.add(sample(pkg+i,4,1,1,1));
        check(distinctTargets(rows,0,self));rows.add(on);check(!distinctTargets(rows,0,self));
        check(mode("CAMERA: foreground; time=123","CAMERA")==Mode.FOREGROUND);
        check(mode("Uid mode: CAMERA: ignore\nCAMERA: allow","CAMERA")==Mode.UNKNOWN);
        check(mode("CAMERA: ask","CAMERA")==Mode.UNKNOWN);
        check(mode("CAMERA: allow\nError: stale","CAMERA")==Mode.UNKNOWN);
        check(mode("RECORD_AUDIO: deny","CAMERA")==Mode.UNKNOWN);
        check(mode("CAMERA: allow\nRECORD_AUDIO: deny","RECORD_AUDIO")==Mode.DENY);
        for(String op:new String[]{"VIBRATE","PLAY_AUDIO"}){
            check(AppCommandPolicy.operationMode(op+": ignore; time=5",op).equals("ignore"));
            check(AppCommandPolicy.operationMode("No operations.\nDefault mode: allow",op).equals("allow"));
            refuse(()->AppCommandPolicy.operationMode("No operations.",op));
            refuse(()->AppCommandPolicy.operationMode(op+": ignore\nUid mode: "+op+": allow",op));
            refuse(()->AppCommandPolicy.operationMode(op+": allow\nError",op));
            refuse(()->AppCommandPolicy.operationMode(op+": allow\n"+op+": allow",op));
            String[] undo={"cmd","appops","set","--user","0",pkg,op,"allow"};
            check(UndoPolicy.normalize(pkg,undo)!=null);
            check(UndoPolicy.normalize(self,undo)==null);
            undo[4]="10";check(UndoPolicy.normalize(pkg,undo)==null);
            undo[4]="0";undo[7]="ignore";check(UndoPolicy.normalize(pkg,undo)==null);
            undo[7]="default";check(UndoPolicy.normalize(pkg,undo)!=null);
            undo[7]="allow";undo[6]="CAMERA";check(UndoPolicy.normalize(pkg,undo)==null);
        }
        refuse(()->AppCommandPolicy.operationMode("CAMERA: allow","CAMERA"));
        int on26=0,on30=0,on35=0;
        for(SpecialPolicy policy:SpecialPolicy.values()){
            if(policy.available(26))on26++;
            if(policy.available(30))on30++;
            if(policy.available(35))on35++;
            check(policy.declared(new String[]{null,policy.permission}));
            check(!policy.declared(new String[]{policy.permission+"_other"}));
            check(!policy.declared(null));
            check(policy.parse(policy.op+": allow")==Mode.ALLOW);
            check(policy.parse("Uid mode: "+policy.op+": ignore")==Mode.IGNORE);
            check(policy.parse("No operations.\nDefault mode: allow")==Mode.DEFAULT);
            check(policy.parse("No operations.\\nDefault mode: allow")==Mode.UNKNOWN);
            check(policy.parse("No operations.\r\nDefault mode: default")==Mode.DEFAULT);
            check(policy.parse("No operations.")==Mode.UNKNOWN);
            check(policy.parse(policy.op+": allow\nUid mode: "+policy.op+": ignore")==Mode.UNKNOWN);
            check(policy.parse(policy.op+": allow\n[输出已截断]")==Mode.UNKNOWN);
            check(policy.parse(policy.op+": allow\nOther response")==Mode.UNKNOWN);
            check(policy.parse("CAMERA: allow")==Mode.UNKNOWN);
        }
        check(on26==4&&on30==5&&on35==6);
        check(SpecialPolicy.USAGE.op.equals("GET_USAGE_STATS"));
        String longText="a".repeat(240);
        check(cleanDescription(longText).equals(longText));
        check(cleanLabel(longText).equals("a".repeat(120)+"…"));
        check(cleanLabel("a".repeat(119)+"\ud83d\udcf1").equals("a".repeat(119)+"…"));
        check(cleanDescription("a".repeat(1024)+"end").equals("a".repeat(1024)+"…"));
        System.out.println("Access permissions: "+checks+" checks passed");
    }
}

