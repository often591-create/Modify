package com.often591.modify;

import java.util.*;

final class MetricReport {
    static String change(int metric,double delta){
        if(!Double.isFinite(delta))return "—";
        if(metric>=13&&metric<=17)return (delta>0?"+":"")+PulseBoard.value(metric,delta);
        return (delta>0?"+":"")+PulseBoard.number(delta)+("%".equals(PulseBoard.UNITS[metric])?" pp":PulseBoard.UNITS[metric]);
    }
    static String html(List<Long> times,List<double[]> data,int mask){
        return html(times,data,mask,null,0,new String[]{"System and window","App CPU uses 100% per core. FPS and frame timing refer to this window. A dash means no reading. Charts follow sample order.","Minimum","Average","Maximum","Reference","Latest","Change"});
    }
    static String html(List<Long> times,List<double[]> data,int mask,double[] reference,long at,String[] copy){
        return html(times,data,mask,reference,at,copy,null);
    }
    static String html(List<Long> times,List<double[]> data,int mask,double[] reference,long at,String[] copy,String notes){
        if(times.size()!=data.size()||times.isEmpty()||times.size()>60)throw new IllegalArgumentException();
        StringBuilder out=new StringBuilder("<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width, initial-scale=1'><title>Modify · Telemetry</title>"
            +"<style>body{font:16px/1.5 system-ui;margin:4% auto;padding:0 16px;max-width:980px;color:#162b47;background:#f4f7fa}header,article{padding:22px;border-radius:20px;background:white}header{background:#142942;color:white}section{display:grid;grid-template-columns:repeat(auto-fit,minmax(260px,1fr));gap:12px;margin:20px 0}h2{font-size:18px;margin:0}p{color:#40536b}svg{width:100%;height:106px}table{border-collapse:collapse;white-space:nowrap}td,th{padding:6px;border-bottom:1px solid #d2dae4;text-align:right}div{overflow:auto}</style>"
            +"<header>MODIFY &nbsp; / &nbsp; LOCAL METRICS<h1>").append(BatchFlow.html(copy[0])).append("</h1>")
            .append(new Date(times.get(0))).append(" → ").append(new Date(times.get(times.size()-1))).append("</header>")
            .append("<p>").append(BatchFlow.html(copy[1])).append("</p>");
        if(reference!=null)out.append("<p>").append(BatchFlow.html(copy[5])).append(" · ").append(new Date(at)).append("</p>");
        if(notes!=null)out.append("<pre style='white-space:pre-wrap'>").append(BatchFlow.html(notes)).append("</pre>");
        out.append("<section>");
        StringBuilder table=new StringBuilder("<div><table><tr><th>Unix ms</th>");
        for(int i=0;i<PulseBoard.LABEL.length;i++)if((mask&(1<<i))!=0){
            String label=BatchFlow.html(PulseBoard.LABEL[i]);
            table.append("<th>").append(label).append("</th>");
            double lo=Double.MAX_VALUE,hi=-Double.MAX_VALUE,sum=0;int n=0;
            for(double[] row:data)if(Double.isFinite(row[i])){lo=Math.min(lo,row[i]);hi=Math.max(hi,row[i]);sum+=row[i];n++;}
            out.append("<article><h2>").append(label).append(" · ").append(n).append("/").append(data.size()).append("</h2>");
            if(n==0){out.append("—</article>");continue;}
            if(reference!=null&&i<reference.length){
                double latest=data.get(data.size()-1)[i];
                out.append("<p>").append(BatchFlow.html(copy[5])).append(" ").append(PulseBoard.value(i,reference[i]))
                    .append(" → ").append(BatchFlow.html(copy[6])).append(" ").append(PulseBoard.value(i,latest))
                    .append("<br>").append(BatchFlow.html(copy[7])).append(" ").append(change(i,latest-reference[i])).append("</p>");
            }
            out.append("<p>").append(BatchFlow.html(copy[2])).append(" ").append(PulseBoard.number(lo))
                .append(" · ").append(BatchFlow.html(copy[3])).append(" ").append(PulseBoard.number(sum/n))
                .append(" · ").append(BatchFlow.html(copy[4])).append(" ").append(PulseBoard.number(hi)).append(" ").append(PulseBoard.UNITS[i]).append("</p>")
                .append("<svg viewBox='0 0 300 100'><path stroke='#bdcddd' d='M0 98H300 M0 50H300 M0 2H300'/>");
            int x0=0,y0=0;boolean last=false;
            for(int k=0;k<data.size();k++){
                double d=data.get(k)[i];if(!Double.isFinite(d)){last=false;continue;}
                int x=4+k*292/Math.max(1,data.size()-1),y=hi==lo?50:4+(int)Math.round(92*(hi-d)/(hi-lo));
                if(last)out.append("<path stroke='#087b76' stroke-width='2' d='M").append(x0).append(" ").append(y0).append(" L").append(x).append(" ").append(y).append("'/>");
                out.append("<circle r='2.6' fill='#087b76' cx='").append(x).append("' cy='").append(y).append("'><title>")
                    .append(PulseBoard.value(i,d)).append("</title></circle>");
                last=true;x0=x;y0=y;
            }
            out.append("</svg></article>");
        }
        table.append("</tr>");
        for(int k=0;k<data.size();k++){
            table.append("<tr><td>").append(times.get(k)).append("</td>");
            for(int i=0;i<PulseBoard.LABEL.length;i++)if((mask&(1<<i))!=0)
                table.append("<td>").append(PulseBoard.value(i,data.get(k)[i])).append("</td>");
            table.append("</tr>");
        }
        return out.append("</section>").append(table).append("</table></div>").toString();
    }
}