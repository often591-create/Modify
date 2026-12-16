package com.often591.modify;

import java.util.Arrays;

/** Journal data must never become arbitrary shell text or target a different object/user. */
public final class UndoPolicyTest {
    private static int checks;
    private static final String PKG = "com.example.demo";
    private static void denied(String scope, String... command) {
        checks++;
        if (UndoPolicy.normalize(scope,command)!=null)
            throw new AssertionError("Unsafe undo accepted: "+scope+" "+Arrays.toString(command));
    }
    private static void accepted(String scope, String[] command, String[] expected) {
        checks++;
        if (!Arrays.equals(UndoPolicy.normalize(scope,command),expected))
            throw new AssertionError("Valid exact undo rejected or altered: "+Arrays.toString(command));
    }
    private static void noState(boolean expected, boolean actual, String label) {
        checks++;
        if (expected!=actual) throw new AssertionError("leavesNoState: "+label);
    }
    public static void main(String[] args) {
        accepted(PKG,new String[]{"pm","enable",PKG},new String[]{"pm","enable","--user","0",PKG});
        accepted(PKG,new String[]{"pm","default-state","--user","0",PKG},new String[]{"pm","default-state","--user","0",PKG});
        accepted(PKG,new String[]{"cmd","package","install-existing",PKG},new String[]{"cmd","package","install-existing","--user","0",PKG});
        denied(PKG,"pm","enable","--user","10",PKG);
        denied(PKG,"pm","enable","--user","all",PKG);
        denied(PKG,"pm","enable","--user","0","com.android.systemui");
        denied(PKG,"sh","-c","pm disable-user com.android.systemui");
        denied(PKG,"pm","enable",PKG+"; reboot");
        denied(PKG,"pm","clear",PKG);
        denied(PKG,"pm","uninstall","--user","0",PKG);
        denied(PKG,"pm","grant","--user","10",PKG,"android.permission.CAMERA");
        denied(PKG,"pm","grant","--user","0","com.example.other","android.permission.CAMERA");
        denied(PKG,"pm","grant","--user","0",PKG,"android.permission.CAMERA\nreboot");
        String[] grant={"pm","grant","--user","0",PKG,"android.permission.CAMERA"};accepted(PKG,grant,grant);
        String[] bg={"cmd","appops","set","--user","0",PKG,"RUN_ANY_IN_BACKGROUND","foreground"};accepted(PKG,bg,bg);
        denied(PKG,"cmd","appops","set","--user","0",PKG,"CAMERA","allow");
        denied(PKG,"cmd","appops","reset",PKG);
        for(String op:AppOpPolicy.RESTRICTABLE){
            String[] restore={"cmd","appops","set","--user","0",PKG,op,"default"};
            accepted(PKG,restore,restore);
            restore[7]="allow";accepted(PKG,restore,restore);
            denied(PKG,"cmd","appops","set","--user","0",PKG,op,"ignore");
            denied(PKG,"cmd","appops","set","--user","10",PKG,op,"allow");
        }
        denied("@system:display","wm","density","420;reboot");
        denied("@system:display","wm","overscan","0,0,100,0");
        String[] density={"wm","density","420"};accepted("@system:display",density,density);
        String[] reset={"wm","size","reset"};accepted("@system:display",reset,reset);
        String[] missing={"settings","--user","0","delete","global","window_animation_scale"};accepted("@system:animation",missing,missing);
        String[] original={"settings","--user","0","put","global","animator_duration_scale","1.00e-1"};accepted("@system:animation",original,original);
        denied("@system:animation","settings","--user","10","put","global","window_animation_scale","1");
        denied("@system:animation","settings","--user","0","put","secure","enabled_accessibility_services","1");
        denied("@system:refresh","settings","--user","0","put","system","peak_refresh_rate","NaN");
        denied("@system:refresh","settings","--user","0","put","system","peak_refresh_rate","Infinity");
        denied("@system:refresh","settings","--user","0","put","system","peak_refresh_rate","1e309");
        String old=FilePolicy.DATA+"/"+PKG+"/files/old.txt", moved=FilePolicy.DATA+"/"+PKG+"/files/new.txt";
        String[] rename={"modify-file","rename",moved,old};accepted("@file:"+old,rename,rename);
        denied("@file:"+old,"modify-file","rename",moved,FilePolicy.DATA+"/com.android.systemui/files/old.txt");
        denied("@file:"+old,"modify-file","rename",moved,FilePolicy.DATA+"/"+PKG+"/files/../old.txt");
        denied("@file:"+old,"modify-file","delete",moved,old);
        denied("@file:"+old,"rm","-rf",old);
        denied("@file:"+old,"modify-file","rename",moved,old+"\n");
        denied("@tool:capture","sh","-c","reboot");
        denied(null,"pm","enable",PKG);
        denied(PKG,(String[])null);
        denied(PKG,"pm",null,PKG);
        // Force stop / cache clean must not block restoring older changes of the same app.
        noState(true,UndoPolicy.leavesNoState(true,true,PKG,"任意标题"),"marked force stop");
        noState(true,UndoPolicy.leavesNoState(true,false,PKG,"强制停止 演示"),"legacy force stop title");
        noState(true,UndoPolicy.leavesNoState(true,false,PKG,"清理缓存 演示"),"legacy cache title");
        noState(false,UndoPolicy.leavesNoState(true,false,PKG,"卸载／移除 演示"),"user uninstall still blocks");
        noState(false,UndoPolicy.leavesNoState(true,false,PKG,"安装 "+PKG+"（1 个 APK）"),"install still blocks");
        noState(false,UndoPolicy.leavesNoState(false,true,PKG,"强制停止 演示"),"reversible record is a real change");
        noState(false,UndoPolicy.leavesNoState(true,true,"@file:"+FilePolicy.DATA+"/"+PKG+"/x","强制停止 x"),"file records never skipped");
        noState(false,UndoPolicy.leavesNoState(true,true,"","强制停止 x"),"legacy record without package");
        noState(false,UndoPolicy.leavesNoState(true,false,PKG,null),"no title");
        // Copy records only protect the destination; rename, delete and purge still cover their source.
        noState(true,UndoPolicy.copiedSource(true,"@file:"+old,"复制 old.txt"),"copy source is read only");
        noState(false,UndoPolicy.copiedSource(true,"@file:"+old,"永久删除 old.txt"),"delete still blocks");
        noState(false,UndoPolicy.copiedSource(false,"@file:"+old,"复制 old.txt"),"reversible record");
        noState(false,UndoPolicy.copiedSource(true,PKG,"复制 x"),"app record");
        System.out.println("UndoPolicyTest: "+checks+" command-scope and exact-restore checks passed");
    }
}

