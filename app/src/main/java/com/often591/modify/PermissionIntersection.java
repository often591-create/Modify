package com.often591.modify;

final class PermissionIntersection {
    static int[][] joint(java.util.List<AccessPolicy.Row> rows){
        int n=AccessPolicy.NAMES.length;
        int[][] counts=new int[n][n];
        for(AccessPolicy.Row row:rows){
            for(int i=0;i<n;i++)if(row.granted(i))
                for(int k=i+1;k<n;k++)if(row.granted(k))counts[i][k]++;
        }
        return counts;
    }
    static boolean excludes(AccessPolicy.Row row,long mask,boolean unknown){
        return row==null||(row.granted&mask)!=0||unknown&&((row.declared&~row.known)&mask)!=0;
    }
    static int state(AccessPolicy.Row row,int i){
        return !row.has(i)?0:!row.known(i)?1:!row.granted(i)?2:3;
    }
    static boolean matches(AccessPolicy.Row row,long mask,int mode,boolean all){
        if(mask==0||row==null)return false;
        long relevant;
        switch(mode){
            case 0:relevant=row.granted;break;
            case 1:relevant=row.declared;break;
            case 2:relevant=row.known&~row.granted;break;
            case 3:relevant=row.declared&~row.known;break;
            default:return false;
        }
        return all?(mask&relevant)==mask:(mask&relevant)!=0;
    }
}
