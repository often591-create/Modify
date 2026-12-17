package com.often591.modify;

/** Two disjoint inclusive ranges over the original recording, in sample order. */
final class LabRanges {
    private final LabRun data;
    private final int[] bounds=new int[4];
    LabRanges(LabRun run){
        data=run;
        int size=data.rows.size();
        originalCount=size;
        if(size<2)throw new IllegalArgumentException();
        int split=size/2;
        for(int i=1;i<size;i++)if(data.rows.get(i).phase!=data.rows.get(i-1).phase){
            split=i;break;
        }
        bounds[1]=split-1;bounds[2]=split;bounds[3]=size-1;
    }
    int at(int handle){return bounds[handle];}
    int size(int side){return bounds[2*side+1]-bounds[2*side]+1;}
    int skipped(){return bounds[2]-bounds[1]-1;}
    boolean appliesTo(LabRun run){return data==run&&data.rows.size()==originalCount;}
    private final int originalCount;
    int move(int handle,int value){
        int low=handle==0?0:bounds[handle-1]+(handle==2?1:0);
        int high=handle==3?data.rows.size()-1:bounds[handle+1]-(handle==1?1:0);
        return bounds[handle]=Math.max(low,Math.min(value,high));
    }
    String label(int handle){
        int i=bounds[handle];
        LabRun.Row row=data.rows.get(i);
        return (row.phase==0?"A":"B")+" #"+(i+1)+" · "+LabRun.fmt(row.ms/1000d)+" s";
    }
    // Analysis only. Keep original elapsed timestamps and phases, including B-only slices.
    LabRun selection(int side){
        if(side!=0&&side!=1)throw new IllegalArgumentException();
        LabRun selected=new LabRun(data.started,data.interval);
        for(int i=bounds[2*side];i<=bounds[2*side+1];i++){
            LabRun.Row row=data.rows.get(i);
            selected.phase=row.phase;
            selected.append(row);
        }
        return selected;
    }
}
