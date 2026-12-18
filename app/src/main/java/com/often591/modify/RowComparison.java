package com.often591.modify;

import java.util.List;

/** Compare labels only. Indices refer to the original unfiltered snapshot. */
final class RowComparison {
    private static final int LIMIT=8192;
    static String report(List<String> labels,int a,int b,String same,String limit){
        String left=labels.get(a),right=labels.get(b);
        String header="A #"+(a+1)+"   ·   B #"+(b+1)+"\n\n";
        if(left.equals(right))return header+same;
        if(left.length()>LIMIT||right.length()>LIMIT)return header+limit;
        String[] x=left.split("\n",-1),y=right.split("\n",-1);
        if(x.length>300||y.length>300)return header+limit;
        OrderedDiff d=new OrderedDiff(x,y);
        StringBuilder out=new StringBuilder(header).append("− ").append(d.removed)
                .append("   + ").append(d.added).append("\n");
        for(String row:d.edits)out.append('\n').append(row);
        return out.toString();
    }
}
