package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.ClipData;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;

/** Single explicit handoff. No provider query before consent, no forwarding foreign intents. */
public final class ReportShareActivity extends Activity {
    private AlertDialog prompt;
    static Uri single(Intent intent,String localPackage){
        if(intent==null||!Intent.ACTION_SEND.equals(intent.getAction())||
                (intent.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION)==0)return null;
        Uri input=intent.getParcelableExtra(Intent.EXTRA_STREAM);
        ClipData clip=intent.getClipData();
        if(clip!=null){
            if(clip.getItemCount()!=1)return null;
            Uri attached=clip.getItemAt(0).getUri();
            if(input!=null&&!input.equals(attached))return null;
            input=attached;
        }
        if(input==null||!"content".equals(input.getScheme())||input.toString().length()>4096)return null;
        String authority=input.getAuthority();
        if(authority==null||authority.isEmpty()||authority.contains("@")||authority.equals(localPackage)
            ||authority.startsWith(localPackage+"."))return null;
        return input;
    }
    @Override protected void attachBaseContext(android.content.Context base){super.attachBaseContext(Appearance.wrap(base));}
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        Uri candidate=null;
        try{
            Uri input=single(getIntent(),getPackageName());
            if(input!=null&&checkUriPermission(input,android.os.Process.myPid(),android.os.Process.myUid(),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION)==PackageManager.PERMISSION_GRANTED)candidate=input;
        }catch(RuntimeException ignored){}
        final Uri uri=candidate;
        prompt=new AlertDialog.Builder(this).setTitle(R.string.share_diagnostic)
            .setMessage(uri==null?R.string.share_denied:R.string.share_note)
            .setNegativeButton(android.R.string.cancel,(d,w)->finish()).setOnCancelListener(d->finish())
            .setPositiveButton(uri==null?R.string.bug_pick:R.string.share_open,(d,w)->{
                Intent open=new Intent(this,BugReportActivity.class);
                if(uri!=null)open.setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try{startActivity(open);}catch(RuntimeException denied){
                    android.widget.Toast.makeText(this,R.string.share_denied,android.widget.Toast.LENGTH_LONG).show();
                }
                finish();
            }).show();
    }
    @Override protected void onDestroy(){if(prompt!=null)prompt.dismiss();super.onDestroy();}
}
