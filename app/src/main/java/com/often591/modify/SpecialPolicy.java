package com.often591.modify;

/** Only declared special access. AppOps modes are observations, not authority to write. */
enum SpecialPolicy {
    INSTALL("REQUEST_INSTALL_PACKAGES","REQUEST_INSTALL_PACKAGES",4,26),
    OVERLAY("SYSTEM_ALERT_WINDOW","SYSTEM_ALERT_WINDOW",2,26),
    SETTINGS("WRITE_SETTINGS","WRITE_SETTINGS",3,26),
    USAGE("PACKAGE_USAGE_STATS","GET_USAGE_STATS",5,26),
    STORAGE("MANAGE_EXTERNAL_STORAGE","MANAGE_EXTERNAL_STORAGE",9,30),
    ALARMS("SCHEDULE_EXACT_ALARM","SCHEDULE_EXACT_ALARM",10,31);

    final String permission,op;
    final int page,min;
    SpecialPolicy(String permission,String op,int page,int min){
        this.permission="android.permission."+permission;this.op=op;this.page=page;this.min=min;
    }
    boolean available(int sdk){return sdk>=min;}
    boolean declared(String[] list){
        if(list!=null)for(String name:list)if(permission.equals(name))return true;
        return false;
    }

    /** A platform default is not a confirmed explicit permission; preserve it as DEFAULT. */
    AccessPolicy.Mode parse(String raw){
        if(!BoundedCommandOutput.isComplete(raw))return AccessPolicy.Mode.UNKNOWN;
        String text=raw.trim();
        if(text.matches("No operations\\.?\\s*\\n\\s*Default mode:\\s*(allow|ignore|deny|default|foreground)"))
            return AccessPolicy.Mode.DEFAULT;
        for(String line:text.split("[\\r\\n]+")){
            String part=line.trim();
            if(part.isEmpty())continue;
            if(part.startsWith("Uid mode:"))part=part.substring(9).trim();
            if(!part.startsWith(op+":"))return AccessPolicy.Mode.UNKNOWN;
        }
        return AccessPolicy.mode(text,op);
    }
}
