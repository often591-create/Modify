// TEST ONLY: fake Android/IPC backend; excluded from app source sets.
package com.often591.modify;
import android.content.Context;import android.content.pm.*;
public class UndoVerifierHarness {
 static int checks; static Context c;
 static void reset(){c=new Context();Shell.queued.clear();Shell.calls=0;Guard.blocked=false;android.os.Looper.main=false;}
 static void response(String s){Shell.queued.add(new Shell.Result(true,s));}
 static void refuse(String s){Shell.queued.add(new Shell.Result(false,s));}
 static void test(boolean want,String...cmd){checks++;Shell.Result result=UndoVerifier.run(c,cmd);if(result.ok!=want)throw new AssertionError(java.util.Arrays.toString(cmd)+": "+result.output);if(!Shell.queued.isEmpty())throw new AssertionError("Unexpected unused response");}
 public static void main(String[]args){
  String p="com.example.demo";
  reset();response("");test(true,"pm","default-state","--user","0",p);
  reset();c.pm.enabled=1;response("");test(false,"pm","default-state","--user","0",p);
  reset();c.pm.enabled=4;response("");test(true,"pm","disable-until-used","--user","0",p);
  reset();response("");test(false,"pm","grant","--user","0",p,"android.permission.CAMERA");
  reset();refuse("SecurityException");test(true,"pm","default-state","--user","0",p);
  reset();c.pm.enabled=3;refuse("SecurityException");test(false,"pm","default-state","--user","0",p);
  reset();refuse("SecurityException");test(true,"pm","revoke","--user","0",p,"android.permission.CAMERA");
  reset();refuse("SecurityException");test(false,"pm","grant","--user","0",p,"android.permission.CAMERA");
  reset();c.pm.permission=0;response("");test(true,"pm","grant","--user","0",p,"android.permission.CAMERA");
  reset();response("");test(true,"pm","revoke","--user","0",p,"android.permission.CAMERA");
  reset();c.pm.perm.protectionLevel=2;test(false,"pm","grant","--user","0",p,"android.permission.CAMERA");if(Shell.calls!=0)throw new AssertionError("Signature permission mutated");
  reset();c.pm.pkg.requestedPermissions=new String[0];test(false,"pm","grant","--user","0",p,"android.permission.CAMERA");
  reset();response("Success");test(true,"cmd","package","install-existing","--user","0",p);
  reset();c.pm.pkg.applicationInfo.flags=ApplicationInfo.FLAG_SYSTEM;response("Success");test(false,"cmd","package","install-existing","--user","0",p);
  reset();response("Success");test(false,"pm","uninstall","-k","--user","0",p);
  reset();c.pm.pkg.applicationInfo.flags=ApplicationInfo.FLAG_SYSTEM;response("Success");test(true,"pm","uninstall","-k","--user","0",p);
  reset();response("");response("RUN_ANY_IN_BACKGROUND: allow");test(false,"cmd","appops","set","--user","0",p,"RUN_ANY_IN_BACKGROUND","ignore");
  reset();response("");response("No operations.");test(true,"cmd","appops","set","--user","0",p,"RUN_ANY_IN_BACKGROUND","default");
  reset();response("");response("unrecognized OEM text");test(false,"cmd","appops","set","--user","0",p,"RUN_ANY_IN_BACKGROUND","default");
  reset();response("");response("No operations.\nDefault mode: allow");test(true,"cmd","appops","set","--user","0",p,"RUN_ANY_IN_BACKGROUND","default");
  reset();response("");response("RUN_ANY_IN_BACKGROUND: allow");test(false,"cmd","appops","set","--user","0",p,"RUN_ANY_IN_BACKGROUND","default");
  reset();response("");response("Uid mode: RUN_ANY_IN_BACKGROUND: default");test(false,"cmd","appops","set","--user","0",p,"RUN_ANY_IN_BACKGROUND","default");
  for(String op:new String[]{"PLAY_AUDIO","VIBRATE"}){
   reset();response("");response(op+": allow");test(true,"cmd","appops","set","--user","0",p,op,"allow");
   reset();response("");response("No operations.\nDefault mode: allow");test(true,"cmd","appops","set","--user","0",p,op,"allow");
   reset();response("");response(op+": ignore");test(false,"cmd","appops","set","--user","0",p,op,"allow");
   reset();response("");response("No operations.");test(false,"cmd","appops","set","--user","0",p,op,"allow");
   reset();response("");response(op+": allow\nUid mode: "+op+": deny");test(false,"cmd","appops","set","--user","0",p,op,"allow");
   reset();response("");refuse("permission denied");test(false,"cmd","appops","set","--user","0",p,op,"allow");
   reset();Guard.blocked=true;test(false,"cmd","appops","set","--user","0",p,op,"allow");
   if(Shell.calls!=0)throw new AssertionError("Protected AppOps changed");
  }
  reset();response("");response("1.0");test(false,"settings","--user","0","delete","global","window_animation_scale");
  reset();response("");response("null");test(true,"settings","--user","0","delete","global","window_animation_scale");
  reset();response("");response("1.00e-1");test(true,"settings","--user","0","put","global","window_animation_scale","1.00e-1");
  reset();response("0");response("");response("Physical density: 440\nOverride density: 420");response("0");test(false,"wm","density","reset");
  reset();response("0");response("");response("Physical density: 440");response("0");test(true,"wm","density","reset");
  reset();response("10");test(false,"wm","density","reset");if(Shell.calls!=1)throw new AssertionError("Secondary user mutated");
  reset();Guard.blocked=true;test(false,"pm","disable-user","--user","0",p);if(Shell.calls!=0)throw new AssertionError("Protected package mutated");
  reset();test(false,"sh","-c","reboot");if(Shell.calls!=0)throw new AssertionError("Unknown command executed");
  reset();response("");response("No operations.\nDefault mode: allow");test(true,"cmd","appops","set","--user","0",p,"WAKE_LOCK","default");
  reset();response("");response("WAKE_LOCK: allow");test(false,"cmd","appops","set","--user","0",p,"WAKE_LOCK","default");
  reset();response("");response("WAKE_LOCK: default");test(true,"cmd","appops","set","--user","0",p,"WAKE_LOCK","default");
  reset();response("");response("Uid mode: WAKE_LOCK: allow");test(false,"cmd","appops","set","--user","0",p,"WAKE_LOCK","allow");
  reset();android.os.Looper.main=true;test(false,"pm","enable","--user","0",p);if(Shell.calls!=0)throw new AssertionError("Main thread executed");
  System.out.println("UndoVerifierHarness: "+checks+" fake-backend readback scenarios passed");
 }
}
