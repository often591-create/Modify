package com.often591.modify;

import java.util.*;

final class MetricReport {
    static String html(List<Long> times,List<double[]> data,int mask){
        if(times.size()!=data.size()||times.isEmpty()||times.size()>60)throw new IllegalArgumentException();
        StringBuilder out=new StringBuilder("<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width, initial-scale=1'><title>Modify · Telemetry</title>"
            +"<style>body{font:16px/1.5 system-ui;margin:4% auto;padding:0 16px;max-width:980px;color:#162b47;background:#f4f7fa}header,article{padding:22px;border-radius:20px;background:white}header{background:#142942;color:white}section{display:grid;grid-template-columns:repeat(auto-fit,minmax(260px,1fr));gap:12px;margin:20px 0}h2{font-size:18px;margin:0}p{color:#40536b}svg{width:100%;height:106px}table{border-collapse:collapse;white-space:nowrap}td,th{padding:6px;border-bottom:1px solid #d2dae4;text-align:right}div{overflow:auto}</style>"
            +"<header>MODIFY &nbsp; / &nbsp; LOCAL METRICS<h1>System &amp; window</h1>")
            .append(new Date(times.get(0))).append(" → ").append(new Date(times.get(times.size()-1))).append("</header>")
            .append("<p>App CPU · 100% = one core. FPS counts rendered app frames. GPU time, P95 and missed deadlines refer to this window. — = no reading. Charts use sample order.</p><section>");
        StringBuilder table=new StringBuilder("<div><table><tr><th>Unix ms</th>");
        for(int i=0;i<PulseBoard.LABEL.length;i++)if((mask&(1<<i))!=0){
            String label=BatchFlow.html(PulseBoard.LABEL[i]);
            table.append("<th>").append(label).append("</th>");
            double lo=Double.MAX_VALUE,hi=-Double.MAX_VALUE,sum=0;int n=0;
            for(double[] row:data)if(Double.isFinite(row[i])){lo=Math.min(lo,row[i]);hi=Math.max(hi,row[i]);sum+=row[i];n++;}
            out.append("<article><h2>").append(label).append(" · ").append(n).append("/").append(data.size()).append("</h2>");
            if(n==0){out.append("—</article>");continue;}
            out.append("<p>↓ ").append(PulseBoard.number(lo)).append(" &nbsp; μ ").append(PulseBoard.number(sum/n))
                .append(" &nbsp; ↑ ").append(PulseBoard.number(hi)).append(" ").append(PulseBoard.UNITS[i]).append("</p>")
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