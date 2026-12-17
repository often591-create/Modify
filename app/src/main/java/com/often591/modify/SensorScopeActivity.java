package com.often591.modify;

import android.app.Activity;
import android.content.*;
import android.hardware.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import static com.often591.modify.Desk.*;

public final class SensorScopeActivity extends Activity implements SensorEventListener {
    private SensorManager manager;
    private Sensor sensor;
    private final List<Sensor> available=new ArrayList<>();
    private SignalWindow data=new SignalWindow();
    private Button toggle,pick,zero;
    private TextView info,readings,speed;
    private Spinner rate;
    private Plot plot;
    private float[] reference;
    private boolean running;
    private long lastDraw;
    private final Runnable draw=this::refresh;
    @Override protected void attachBaseContext(Context base){super.attachBaseContext(Appearance.wrap(base));}
    private static String unit(int type){
        switch(type){
            case Sensor.TYPE_ACCELEROMETER:case Sensor.TYPE_GRAVITY:case Sensor.TYPE_LINEAR_ACCELERATION:return "m/s²";
            case Sensor.TYPE_GYROSCOPE:return "rad/s";
            case Sensor.TYPE_MAGNETIC_FIELD:return "µT";
            case Sensor.TYPE_PRESSURE:return "hPa";
            case Sensor.TYPE_LIGHT:return "lx";
            case Sensor.TYPE_PROXIMITY:return "cm";
            case Sensor.TYPE_AMBIENT_TEMPERATURE:return "°C";
            case Sensor.TYPE_RELATIVE_HUMIDITY:return "%";
            default:return null;
        }
    }
    @Override protected void onCreate(android.os.Bundle state){
        super.onCreate(state);requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout page=Ui.page(this);top(this,page,getString(R.string.sensor_title),null);
        manager=getSystemService(SensorManager.class);
        if(manager!=null)try{
            for(Sensor s:manager.getSensorList(Sensor.TYPE_ALL))if(unit(s.getType())!=null)available.add(s);
        }catch(RuntimeException unavailable){available.clear();}
        if(available.isEmpty()){Ui.text(page,getString(R.string.sensor_none),16);return;}
        sensor=available.get(0);
        for(Sensor s:available)if(s.getType()==Sensor.TYPE_ACCELEROMETER){sensor=s;break;}
        LinearLayout card=panel(page);
        pick=Ui.button(card,getString(R.string.sensor_pick),v->{
            List<String> rows=new ArrayList<>();
            for(Sensor s:available)rows.add(s.getName()+"\n"+s.getStringType()+" · "+unit(s.getType()));
            SearchPicker.show(this,R.string.sensor_pick,rows,i->{sensor=available.get(i);reset();});
        });secondary(pick);
        info=Ui.text(card,"",14);
        Ui.text(card,getString(R.string.sensor_rate),13);
        rate=new Spinner(this);card.addView(rate,lp(-1,-2));
        rate.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"10 Hz","25 Hz","50 Hz"}));
        LinearLayout controls=line(this,true);card.addView(controls);
        toggle=Ui.button(controls,getString(R.string.fps_start),v->{
            if(running){stop();return;}
            reset();
            try{running=manager.registerListener(this,sensor,new int[]{100000,40000,20000}[Math.max(0,rate.getSelectedItemPosition())]);}
            catch(RuntimeException denied){running=false;}
            if(!running)Toast.makeText(this,R.string.sensor_none,Toast.LENGTH_SHORT).show();
            refresh();
        });toggle.setLayoutParams(flex());gap(controls,8);
        zero=Ui.button(controls,getString(R.string.sensor_zero),v->{
            reference=reference==null?data.points.getLast().value.clone():null;
            refresh();
        });zero.setLayoutParams(flex());secondary(zero);
        speed=Ui.text(card,"",15);
        plot=new Plot();card.addView(plot,lp(-1,dp(this,180)));
        Ui.text(card,getString(R.string.sensor_label),13);
        readings=Ui.text(card,"",14);readings.setTypeface(Typeface.MONOSPACE);
        Ui.text(page,getString(R.string.sensor_note),13);reset();Motion.rows(page);
    }
    private static String format(double value){return Double.isFinite(value)?String.format(Locale.ROOT,"%.4g",value):"—";}
    private void reset(){
        data=new SignalWindow();reference=null;lastDraw=0;
        String label=sensor.getName()+" · "+unit(sensor.getType())+"\n"+sensor.getVendor()+" · "+sensor.getStringType()+"\n"+
            getString(R.string.sensor_specs,format(sensor.getMaximumRange()),format(sensor.getResolution()),sensor.getMinDelay(),format(sensor.getPower()));
        info.setText(label);refresh();
    }
    private void refresh(){
        plot.removeCallbacks(draw);lastDraw=android.os.SystemClock.uptimeMillis();
        toggle.setText(running?R.string.lab_stop:R.string.fps_start);
        pick.setEnabled(!running);rate.setEnabled(!running);zero.setEnabled(!data.points.isEmpty());
        zero.setText(reference==null?R.string.sensor_zero:R.string.sensor_raw);
        String label=data.points.size()+" / "+SignalWindow.LIMIT+"  ·  "+format(data.hz())+" Hz";
        speed.setText(label);
        StringBuilder text=new StringBuilder();
        for(int i=0;i<data.axes;i++){
            if(i>0)text.append('\n');
            text.append("XYZ".charAt(i));
            for(double value:data.axis(i,reference==null?0:reference[i]))text.append("  ").append(format(value));
        }
        if(running&&data.points.isEmpty())text.append(getString(R.string.sensor_wait));
        readings.setText(text);plot.invalidate();
    }
    @Override public void onSensorChanged(SensorEvent event){
        if(!running||event.sensor!=sensor)return;
        if(!data.add(event.timestamp,event.values))return;
        if(reference!=null&&reference.length!=data.axes)reference=null;
        long age=android.os.SystemClock.uptimeMillis()-lastDraw;
        if(age>=100)refresh();
        else{plot.removeCallbacks(draw);plot.postDelayed(draw,100-age);}
    }
    @Override public void onAccuracyChanged(Sensor s,int accuracy){}
    private void stop(){
        if(!running)return;
        running=false;manager.unregisterListener(this);refresh();
    }
    @Override protected void onPause(){stop();super.onPause();}
    private final class Plot extends View {
        final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        final int[] colors={blue(SensorScopeActivity.this),Ui.dark(SensorScopeActivity.this)?0xff64dfbf:0xff00795c,
            Ui.dark(SensorScopeActivity.this)?0xffffaa80:0xffb44516};
        Plot(){super(SensorScopeActivity.this);pen.setTextSize(dp(getContext(),13));}
        private double value(SignalWindow.Point p,int i){return (double)p.value[i]-(reference==null?0:reference[i]);}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            if(data.points.isEmpty())return;
            long first=data.points.getFirst().at,elapsed=Math.max(1,data.points.getLast().at-first);
            double peak=1e-9;
            for(SignalWindow.Point p:data.points)for(int i=0;i<data.axes;i++)peak=Math.max(peak,Math.abs(value(p,i)));
            float center=getHeight()*.55f,amp=getHeight()*.40f;
            pen.setColor(edge(getContext()));pen.setStrokeWidth(dp(getContext(),1));c.drawLine(0,center,getWidth(),center,pen);
            pen.setStrokeWidth(dp(getContext(),2));
            for(int i=0;i<data.axes;i++){
                pen.setColor(colors[i]);c.drawText("XYZ",i,i+1,i*getWidth()/3f,dp(getContext(),14),pen);
                float px=-1,py=0;
                for(SignalWindow.Point p:data.points){
                    float x=getWidth()*((p.at-first)/(float)elapsed),y=center-(float)(value(p,i)/peak)*amp;
                    if(px>=0)c.drawLine(px,py,x,y,pen);px=x;py=y;
                }
                c.drawCircle(px,py,dp(getContext(),3),pen);
            }
        }
    }
}
