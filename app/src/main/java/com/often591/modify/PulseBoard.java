package com.often591.modify;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static com.often591.modify.Desk.*;

/** A window-local sampler. No overlay permission, no drawing outside this app. */
final class PulseBoard {
    static final String[] LABEL={"CPU · Modify","RAM","Battery","Battery °C","FPS · Modify","GPU ms","P95 ms","Jank","CPU · Shizuku","CPU °C","GPU °C","Skin °C",
        "I · Battery","U · Battery","P · Battery","E · Discharge","Time · Discharge","Avg · Discharge",
        "FPS · Surface","P95 · Surface",">33.33 ms","Intervals","Remaining · Battery",
        "P99 · Surface","Max · Surface","Slow · Surface","Sample · Surface","Coverage · Discharge","Peak · Discharge","Skipped · Discharge"};
    static final String[] UNITS={"%","%","%","°C","","ms","ms","","%","°C","°C","°C","mA","V","W","mWh","s","W","","ms","","","mWh","ms","ms","%","s","%","W",""};
    static final int DEFAULT=511;
    static final int LOCAL=15;
    static final int ALL=(1<<LOCAL)-1;
    static final int POWER=7<<12,ENERGY=(7<<15)|(1<<22)|(7<<27),GAME=(15<<18)|(15<<23);
    static final int[] PERIOD={1000,2000,5000};
    static final Map<Activity,PulseBoard> boards=new WeakHashMap<>();
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("home",0);}
    static int period(Context c){return PERIOD[prefs(c).getInt("cadence2",0)];}
    static String number(double d){
        if(!Double.isFinite(d))return "—";
        // Exact tenths are common for temperature, battery and frame counts.
        int tenths=(int)(Math.abs(d)*10);
        if(tenths/10d==Math.abs(d))
            return (Double.doubleToRawLongBits(d)<0?"-":"")+(tenths/10)+"."+(tenths%10);
        return String.format(Locale.ROOT,"%.1f",d);
    }
    static String value(int id,double d){
        if(!Double.isFinite(d))return "—";
        if((id>=13&&id<=17&&id!=16)||id==26||id==28)return String.format(Locale.ROOT,"%.3f",d)+UNITS[id];
        return number(d)+UNITS[id];
    }
    static final class Frames {
        long[] times;
        int count,stored,jank,gpus,missing;
        long gpu;
        void add(long duration,long limit,long gpuTime,int lost){
            missing+=Math.max(0,lost);
            if(duration<0)return;
            count++;
            if(times==null)times=new long[2048];
            if(stored<times.length)times[stored++]=duration;
            if(limit>0&&duration>limit)jank++;
            if(gpuTime>=0){gpu+=gpuTime;gpus++;}
        }
        double[] consume(long elapsed){
            if(stored>1)Arrays.sort(times,0,stored);
            double[] r={elapsed<=0||missing>0?Double.NaN:count*1000d/elapsed,
                gpus==0?Double.NaN:gpu/1e6/gpus,
                stored==0?Double.NaN:times[(int)Math.ceil(stored*.95)-1]/1e6,
                stored==0?Double.NaN:jank};
            count=stored=jank=gpus=missing=0;gpu=0;return r;
        }
    }
    static final class Trend extends View {
        final List<Double> values=new ArrayList<>();
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        Trend(Context c){super(c);}
        void add(double d){
            if(values.size()>=60)values.remove(0);
            values.add(d);invalidate();
        }
        @Override protected void onDraw(Canvas c){
            float w=getWidth(),h=getHeight();
            double low=Double.MAX_VALUE,high=-Double.MAX_VALUE;
            for(double d:values)if(Double.isFinite(d)){low=Math.min(low,d);high=Math.max(high,d);}
            paint.setStrokeWidth(dp(getContext(),1));paint.setColor(edge(getContext()));
            for(int i=0;i<3;i++)c.drawLine(0,6+i*(h-12)/2,w,6+i*(h-12)/2,paint);
            if(high<low)return;
            paint.setColor(blue(getContext()));paint.setStrokeWidth(dp(getContext(),2));
            float px=0,py=0;boolean last=false;
            for(int i=0;i<values.size();i++){
                double d=values.get(i);
                if(!Double.isFinite(d)){last=false;continue;}
                float x=6+(w-12)*i/Math.max(1,values.size()-1);
                float y=high==low?h/2:6+(h-12)*(float)((high-d)/(high-low));
                if(last)c.drawLine(px,py,x,y,paint);
                if(values.size()<20||i==values.size()-1)c.drawCircle(x,y,dp(getContext(),3),paint);
                px=x;py=y;last=true;
            }
        }
    }
    interface Receiver {void sample(double[] data);}
    static void resume(Activity a){
        pause(a);
        if(prefs(a).getBoolean("float2",false)||a instanceof StudioActivity&&((StudioActivity)a).watching()){
            PulseBoard b=new PulseBoard(a);boards.put(a,b);b.start();
        }
    }
    static void pause(Activity a){
        PulseBoard b=boards.remove(a);
        if(b==null)return;
        b.stopped.set(true);b.handler.removeCallbacksAndMessages(null);
        if(b.hud!=null&&b.hud.getParent() instanceof ViewGroup)((ViewGroup)b.hud.getParent()).removeView(b.hud);
        if(b.attached)try{a.getWindow().removeOnFrameMetricsAvailableListener(b.listener);}catch(RuntimeException ignored){}
    }
    final Activity a;
    final Handler handler=new Handler(Looper.getMainLooper());
    final Frames frames=new Frames();
    final AtomicBoolean stopped=new AtomicBoolean();
    final Window.OnFrameMetricsAvailableListener listener;
    boolean attached,pending;
    long tick,cpu,frameStart;
    int index;
    TextView hud;
    MonitorData.Cpu previous;
    Object source;
    double system=Double.NaN;
    boolean heatPending;
    long heatAt;
    double[] heat;
    PulseBoard(Activity a){
        this.a=a;
        float hz=a.getWindowManager().getDefaultDisplay().getRefreshRate();
        long fallback=hz>0?(long)(1e9/hz):0;
        listener=(w,m,lost)->{
            long limit=Build.VERSION.SDK_INT>=31?m.getMetric(FrameMetrics.DEADLINE):-1;
            frames.add(m.getMetric(FrameMetrics.TOTAL_DURATION),limit>0?limit:fallback,
                Build.VERSION.SDK_INT>=31?m.getMetric(FrameMetrics.GPU_DURATION):-1,lost);
        };
    }
    private int selected(){
        int mask=prefs(a).getInt("metrics2",DEFAULT);
        if(hud==null)return mask;
        for(int i=0;i<LOCAL&&(mask&(1<<index))==0;i++)index=(index+1)%LOCAL;
        return a instanceof StudioActivity&&((StudioActivity)a).watching()?mask:mask&(1<<index);
    }
    private void trackFrames(int mask){
        boolean need=(mask&0xf0)!=0;
        if(need==attached)return;
        try{
            if(need)a.getWindow().addOnFrameMetricsAvailableListener(listener,handler);
            else a.getWindow().removeOnFrameMetricsAvailableListener(listener);
            attached=need;
            frameStart=SystemClock.elapsedRealtime();
            frames.consume(0);
        }catch(RuntimeException ignored){}
    }
    void start(){
        if(prefs(a).getBoolean("float2",false))addHud();
        int mask=selected();
        trackFrames(mask);
        tick=SystemClock.elapsedRealtime();
        cpu=(mask&1)!=0?android.os.Process.getElapsedCpuTime():-1;
        handler.postDelayed(this::read,period(a));
    }
    void addHud(){
        ViewGroup host=a.findViewById(android.R.id.content);
        if(!(host instanceof FrameLayout))return;
        int slop=ViewConfiguration.get(a).getScaledTouchSlop();
        hud=new TextView(a){
            float x,y,left,top;boolean moved;
            @Override public boolean performClick(){return super.performClick();}
            @Override public boolean onTouchEvent(MotionEvent ev){
                float dx=ev.getRawX()-x,dy=ev.getRawY()-y;
                switch(ev.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:
                        x=ev.getRawX();y=ev.getRawY();left=getX();top=getY();moved=false;break;
                    case MotionEvent.ACTION_MOVE:
                        if(Math.hypot(dx,dy)>slop)moved=true;
                        if(moved){
                            cancelLongPress();
                            setX(Math.max(0,Math.min(host.getWidth()-getWidth(),left+dx)));
                            setY(Math.max(0,Math.min(host.getHeight()-getHeight(),top+dy)));
                            return true;
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                        if(!moved&&isPressed()&&isAttachedToWindow()){
                            cancelLongPress();setPressed(false);performClick();return true;
                        }
                        setPressed(false);return true;
                }
                return super.onTouchEvent(ev);
            }
        };
        hud.setTextColor(Color.WHITE);hud.setTextSize(12);hud.setTypeface(Typeface.DEFAULT_BOLD);
        hud.setText(LABEL[0]);
        surface(hud,0xeb182544,15,false);pad(hud,12,7);
        // A changing numeric width must not resize the whole window each second.
        hud.setGravity(Gravity.CENTER);
        hud.setFontFeatureSettings("tnum");
        hud.setMinWidth((int)Math.ceil(hud.getPaint().measureText("CPU · Modify   100.0%"))+dp(a,24));
        hud.forceHasOverlappingRendering(false);
        hud.setElevation(dp(a,12));hud.setTag("pulse.hud");
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.START);
        lp.topMargin=dp(a,68);lp.leftMargin=dp(a,8);host.addView(hud,lp);
        hud.setOnClickListener(v->{index=(index+1)%LOCAL;trackFrames(selected());});
        hud.setOnLongClickListener(v->{prefs(a).edit().putBoolean("float2",false).apply();resume(a);return true;});
    }
    static double[] device(Context a){return device(a,DEFAULT);}
    private static double[] device(Context a,int mask){return device(a,mask,null,0);}
    static double[] device(Context a,int mask,BatteryWindow window,int period){
        return device(a,mask,window,period,(mask&(12|POWER))==0?null:a.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED)));
    }
    static double[] device(Context a,int mask,BatteryWindow window,int period,Intent power){
        double[] d=new double[LABEL.length];Arrays.fill(d,Double.NaN);
        if((mask&2)!=0){
            ActivityManager.MemoryInfo mem=new ActivityManager.MemoryInfo();
            a.getSystemService(ActivityManager.class).getMemoryInfo(mem);
            if(mem.totalMem>0)d[1]=100d*(mem.totalMem-mem.availMem)/mem.totalMem;
        }
        if((mask&(12|POWER))==0)return d;
        if((mask&POWER)!=0){
            boolean unplugged=false;
            if(power!=null){
                int voltage=power.getIntExtra(BatteryManager.EXTRA_VOLTAGE,0);
                if(voltage>0&&voltage<=30000)d[13]=voltage/1000d;
                try{
                    BatteryManager meter=a.getSystemService(BatteryManager.class);
                    long current=meter.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
                    d[14]=BatteryWindow.watts(current,voltage);
                    if(current==0||Double.isFinite(BatteryWindow.watts(current,1000)))d[12]=current/1000d;
                    if(window!=null){
                        long energy=meter.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER);
                        if(energy>0&&energy!=Long.MAX_VALUE)d[22]=energy/1e6;
                    }
                }catch(RuntimeException ignored){}
                unplugged=BatteryWindow.discharging(power.getIntExtra(BatteryManager.EXTRA_PLUGGED,-1),
                    power.getIntExtra(BatteryManager.EXTRA_STATUS,-1));
            }
            if(window!=null)window.append(d,SystemClock.elapsedRealtime(),period,unplugged);
        }
        if(power!=null){
            int scale=power.getIntExtra(BatteryManager.EXTRA_SCALE,0),level=power.getIntExtra(BatteryManager.EXTRA_LEVEL,-1);
            if(scale>0&&level>=0)d[2]=100d*level/scale;
            if(power.hasExtra(BatteryManager.EXTRA_TEMPERATURE))d[3]=power.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,0)/10d;
        }
        return d;
    }
    void read(){
        if(stopped.get())return;
        long now=SystemClock.elapsedRealtime(),elapsed=now-tick;
        int mask=selected();
        trackFrames(mask);
        double[] d=device(a,mask);
        long used=(mask&1)!=0?android.os.Process.getElapsedCpuTime():-1;
        if(cpu>=0&&used>=0&&elapsed>0)d[0]=100d*(used-cpu)/elapsed;
        cpu=used;tick=now;
        if(attached){
            System.arraycopy(frames.consume(now-frameStart),0,d,4,4);
            frameStart=now;
        }
        Object session=(mask&0xf00)==0?null:Shell.connectionIdentity();
        if(session!=source){source=session;system=Double.NaN;previous=null;heat=null;heatAt=0;}
        if(session!=null&&(mask&0xe00)!=0&&prefs(a).getBoolean("pro",false)){
            if(heat!=null){System.arraycopy(heat,0,d,9,3);heat=null;}
            if(!heatPending&&(heatAt==0||now-heatAt>=5000)){
                heatAt=now;heatPending=true;
                Shell.background(()->{
                    double[] result=null;
                    try{
                        if(!stopped.get()){
                            Shell.Result reading=Shell.runNow("dumpsys","thermalservice");
                            if(reading.ok)result=ThermalReadings.parse(reading.output);
                        }
                    }catch(RuntimeException ignored){}
                    double[] sample=result;
                    Shell.ui(()->{
                        heatPending=false;
                        if(!stopped.get()&&session==Shell.connectionIdentity())heat=sample;
                    });
                });
            }
        }
        if(session!=null&&!pending&&(mask&256)!=0&&prefs(a).getBoolean("pro",false)){
            d[8]=system;system=Double.NaN;pending=true;
            Shell.background(()->{
                MonitorLoop.Sample sample;
                try{sample=new MonitorReader(a).read(MonitorLoop.Topic.CPU,stopped);}
                catch(RuntimeException e){sample=null;}
                MonitorLoop.Sample result=sample;
                Shell.ui(()->{
                    pending=false;
                    if(stopped.get()||session!=Shell.connectionIdentity()||result==null)return;
                    Double u=result.systemCpuPercent!=null?result.systemCpuPercent:MonitorData.usage(previous,result.cpu);
                    previous=result.cpu;system=u==null?Double.NaN:u;
                });
            });
        }
        if(hud!=null){
            String text=LABEL[index]+"   "+value(index,d[index]);
            String sourceNote=Trust.source(a,index);
            if(!sourceNote.isEmpty())text+="\n"+sourceNote;
            if(!text.contentEquals(hud.getText()))hud.setText(text);
        }
        if(a instanceof Receiver)((Receiver)a).sample(d);
        handler.postDelayed(this::read,period(a));
    }
}