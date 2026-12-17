package com.often591.modify;

import java.util.*;

final class SignalSpectrum {
    final double[][] amplitudes;
    final double resolution,jitter;
    final int[] peak;
    final int samples;
    SignalSpectrum(SignalWindow data){
        SignalWindow.Point[] points=data.points.toArray(new SignalWindow.Point[0]);
        samples=points.length;
        if(samples<32)throw new IllegalArgumentException();
        resolution=data.hz()/samples;
        peak=new int[data.axes];
        amplitudes=new double[data.axes][samples/2+1];
        double period=1e9/data.hz(),maxDeviation=0;
        for(int i=1;i<samples;i++){
            double dt=points[i].at-points[i-1].at;
            maxDeviation=Math.max(maxDeviation,Math.abs(dt/period-1));
        }
        jitter=maxDeviation;
        if(jitter>.2)return;
        // DC rejection and coherent gain correction for a Hann window.
        double[] w=new double[samples];double sum=0;
        for(int i=0;i<samples;i++){w[i]=.5-.5*Math.cos(2*Math.PI*i/(samples-1));sum+=w[i];}
        for(int axis=0;axis<data.axes;axis++){
            double mean=data.axis(axis,0)[3];
            for(int k=1;k<=samples/2;k++){
                double real=0,imag=0;
                for(int i=0;i<samples;i++){
                    double angle=2*Math.PI*k*i/samples;
                    double v=(points[i].value[axis]-mean)*w[i];
                    real+=v*Math.cos(angle);imag-=v*Math.sin(angle);
                }
                double[] a=amplitudes[axis];
                a[k]=Math.hypot(real,imag)*(2*k==samples?1:2)/sum;
                if(a[k]>a[peak[axis]])peak[axis]=k;
            }
        }
    }
    static String csv(SignalWindow data){
        StringBuilder out=new StringBuilder("elapsed_ns");
        for(int i=0;i<data.axes;i++)out.append(',').append("xyz".charAt(i));
        out.append("\r\n");
        for(SignalWindow.Point point:data.points){
            out.append(point.at-data.points.getFirst().at);
            for(float value:point.value)out.append(',').append(value);
            out.append("\r\n");
        }
        return out.toString();
    }
}
