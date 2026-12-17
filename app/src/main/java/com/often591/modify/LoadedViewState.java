package com.often591.modify;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Retained in memory only. Never hold an Activity, adapter, file action or selected object. */
final class LoadedViewState {
    final String query,group,anchor;
    final int order,window,band,top;
    final boolean byBand;
    LoadedViewState(String query,int order,int window,String group,boolean byBand,int band,String anchor,int top){
        this.query=query;this.order=order;this.window=window;this.group=group;this.byBand=byBand;
        this.band=band;this.anchor=anchor;this.top=top;
    }
    String groupFor(String[] bands,String directory,String other){
        if(!byBand&&band==-2)return directory;
        if(!byBand&&band==-3)return other;
        return byBand&&band>=0&&band<bands.length?bands[band]:group;
    }
    <T> int locate(List<T> visible,Function<T,String> key){
        if(anchor==null)return -1;
        for(int i=0;i<visible.size();i++)if(anchor.equals(key.apply(visible.get(i))))return i;
        return -1;
    }
    static final class Folders extends LinkedHashMap<String,LoadedViewState>{
        Folders(){super(16,0.75f,true);}
        @Override protected boolean removeEldestEntry(Map.Entry<String,LoadedViewState> entry){
            return size()>12;
        }
    }
}
