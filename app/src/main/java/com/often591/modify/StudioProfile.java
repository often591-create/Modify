package com.often591.modify;

import android.content.*;
import org.json.*;
import java.util.*;

/** Allow-list only. Never serialize execution history, device addresses, grants or pro authorization. */
final class StudioProfile {
    static final String UNDO="undoProfile2";
    private static final Map<String,Integer> limits=new HashMap<>();
    static{
        for(String k:new String[]{"compact","origin","touchFeedback","device2","float2","follow21","slim21"})limits.put(k,-1);
        for(String k:new String[]{"appearance","layout","motion","cadence2"})limits.put(k,2);
        limits.put("palette",3);limits.put("style",5);limits.put("zoomStyle",4);
        limits.put("metrics2",PulseBoard.ALL);
        limits.put("duration2",160);limits.put("corner2",45);limits.put("depth2",150);
        for(Module m:Module.values())for(String k:new String[]{"motion","style","zoomStyle"})
            limits.put("tool."+m.name()+"."+k,limits.get(k));
        for(int i=1;i<=9;i++)limits.put("slot."+i,-2);
        limits.put("pin2",-2);limits.put("stars",-3);limits.put("pinOrder",-4);
    }
    static String encode(SharedPreferences prefs)throws JSONException{
        JSONObject values=new JSONObject();
        for(Map.Entry<String,?> e:prefs.getAll().entrySet())if(limits.containsKey(e.getKey())){
            Object value=e.getValue();
            values.put(e.getKey(),value instanceof Set?new JSONArray((Set<?>)value):value);
        }
        return new JSONObject().put("format","Modify.preferences").put("version",1).put("values",values).toString();
    }
    static JSONObject check(String raw)throws JSONException{
        if(raw.length()>32768)throw new JSONException("size");
        JSONTokener reader=new JSONTokener(raw);
        JSONObject root=new JSONObject(reader);
        if(reader.nextClean()!=0||root.length()!=3||!"Modify.preferences".equals(root.opt("format"))||
            !Integer.valueOf(1).equals(root.opt("version")))throw new JSONException("format");
        JSONObject values=root.getJSONObject("values");
        Set<String> assigned=new HashSet<>();
        for(Iterator<String> it=values.keys();it.hasNext();){
            String k=it.next();Integer max=limits.get(k);Object v=values.get(k);
            if(max==null)throw new JSONException("field");
            if(max==-1&&v instanceof Boolean)continue;
            if(max==-2&&v instanceof String&&Module.byName((String)v)!=null){
                if(k.startsWith("slot.")&&!assigned.add((String)v))throw new JSONException("duplicate");
                continue;
            }
            if(max==-3||max==-4){
                JSONArray a;
                if(max==-3)a=values.getJSONArray(k);
                else if(v instanceof String)a=((String)v).isEmpty()?new JSONArray():new JSONArray(Arrays.asList(((String)v).split(",",-1)));
                else throw new JSONException("order");
                Set<String> names=new HashSet<>();
                for(int i=0;i<a.length();i++){
                    String name=a.getString(i);
                    if(Module.byName(name)==null||!names.add(name))throw new JSONException("tool");
                }
                continue;
            }
            int min=k.equals("metrics2")?1:k.equals("duration2")?50:0;
            if(!(v instanceof Integer)||(int)v<min||(int)v>max)throw new JSONException("range");
        }
        return values;
    }
    static boolean apply(SharedPreferences prefs,String raw)throws JSONException{
        JSONObject data=check(raw);
        String previous=encode(prefs);
        JSONObject existing=check(previous);
        SharedPreferences.Editor e=prefs.edit().putString(UNDO,previous);
        for(String k:limits.keySet()){
            Object v=data.opt(k);
            if(v==null){if(existing.has(k))e.remove(k);}
            else if(v instanceof Integer)e.putInt(k,(Integer)v);
            else if(v instanceof Boolean)e.putBoolean(k,(Boolean)v);
            else if(v instanceof String)e.putString(k,(String)v);
            else{
                JSONArray a=(JSONArray)v;Set<String> set=new HashSet<>();
                for(int i=0;i<a.length();i++)set.add(a.getString(i));
                e.putStringSet(k,set);
            }
        }
        return e.commit();
    }
}