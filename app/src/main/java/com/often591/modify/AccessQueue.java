package com.often591.modify;

import android.content.Context;
import java.util.ArrayList;
import java.util.List;

/** One reviewed, single-permission withdrawal queue. Stop is honored before each next app. */
final class AccessQueue {
    private final Context app;
    private final Object session;
    private final List<AccessPolicy.Row> rows;
    private final int index;
    final StringBuilder report=new StringBuilder();
    int finished,verified;
    boolean stopped,complete;
    Runnable observer;
    AccessQueue(Context context,List<AccessPolicy.Row> targets,int permission,Object token){
        app=context.getApplicationContext();
        rows=new ArrayList<>(targets);index=permission;session=token;
        if(!AccessPolicy.distinctTargets(rows,index,app.getPackageName()))throw new IllegalArgumentException();
    }
    int size(){return rows.size();}
    void stop(){stopped=true;}
    void next(){
        if(complete)return;
        if(finished==size()||stopped||session==null||Shell.connectionIdentity()!=session){
            if(finished<size())stopped=true;
            complete=true;
            if(observer!=null)observer.run();
            return;
        }
        AccessPolicy.Row item=rows.get(finished);
        PermissionControl.change(app,item,AccessPolicy.permission(index),true,true,session,result->{
            finished++;
            if(result.ok)verified++;
            report.append(result.ok?"✓  ":"×  ").append(item.pkg).append('\n')
                    .append(result.output.length()>320?result.output.substring(0,320):result.output).append("\n\n");
            if(finished<rows.size()&&observer!=null)observer.run();
            next();
        });
    }
}
