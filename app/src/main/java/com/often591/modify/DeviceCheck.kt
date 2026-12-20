package com.often591.modify

import android.app.Activity
import android.app.AlertDialog
import android.content.*
import android.os.*
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference

/** One explicit foreground run. No persistent log, serial, app inventory or service. */
internal object DeviceCheck {
    const val EXPORT = 2481
    private const val PERIOD = 10000
    private val main = Handler(Looper.getMainLooper())
    private var run: Run? = null
    private var screen = ""
    private var owner = WeakReference<Activity>(null)
    private val leave = Runnable { run?.stop("background") }

    @JvmStatic fun resume(a:Activity) {
        if(run?.active!=true) return
        main.removeCallbacks(leave)
        owner=WeakReference(a)
        screen=ToolProfiles.owner(a)?.name ?: if(a is MainActivity)"HOME" else "OTHER"
    }
    @JvmStatic fun pause(a:Activity) {
        if(run?.active==true && owner.get()===a){
            owner.clear()
            main.postDelayed(leave,1500)
        }
    }

    internal class Run(private val c:Context,val duration:Long) : Runnable {
        private val start=SystemClock.elapsedRealtime()
        private val epoch=System.currentTimeMillis()
        private val baselineBrightness=runCatching { android.provider.Settings.System.getInt(
            c.contentResolver,android.provider.Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(-1)
        private val hz=owner.get()?.let {
            if(Build.VERSION.SDK_INT>=30)it.display?.refreshRate
            else @Suppress("DEPRECATION") it.windowManager.defaultDisplay.refreshRate
        }
        private val cpu=android.os.Process.getElapsedCpuTime()
        private val window=BatteryWindow()
        private val samples=JSONArray()
        private var reason="running"
        private var last=0L
        private var latest=DoubleArray(PulseBoard.LABEL.size){Double.NaN}
        private var listening=false
        private val fields=mapOf(1 to "ram_used_pct",2 to "battery_pct",3 to "battery_C",12 to "current_mA",
            13 to "voltage_V",14 to "device_W",15 to "discharge_mWh",16 to "valid_s",
            17 to "mean_discharge_W",27 to "coverage_pct",29 to "skipped")
        val active get()=reason=="running"
        private val receiver=object:BroadcastReceiver(){
            override fun onReceive(context:Context,intent:Intent){
                if(!BatteryWindow.discharging(intent.getIntExtra(BatteryManager.EXTRA_PLUGGED,-1),
                    intent.getIntExtra(BatteryManager.EXTRA_STATUS,-1)))window.interrupt()
            }
        }
        fun begin() {
            if(listening || !active)return
            try {
                val f=IntentFilter(Intent.ACTION_BATTERY_CHANGED)
                if(Build.VERSION.SDK_INT>=33)c.registerReceiver(receiver,f,Context.RECEIVER_NOT_EXPORTED)
                else c.registerReceiver(receiver,f)
                listening=true
                run()
            } catch(_:RuntimeException){stop("sensor_error")}
        }
        override fun run() {
            if(!active)return
            if(owner.get()==null){main.postDelayed(this,500);return}
            val elapsed=SystemClock.elapsedRealtime()-start
            val battery=try { c.registerReceiver(null,IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }
                catch(_:RuntimeException){null}
            latest=try {PulseBoard.device(c,14 or PulseBoard.POWER,window,PERIOD,battery)}
                catch(_:RuntimeException){window.interrupt();DoubleArray(PulseBoard.LABEL.size){Double.NaN}}
            val row=JSONObject().put("elapsed_ms",elapsed).put("screen",screen)
                .put("process_cpu_ms",android.os.Process.getElapsedCpuTime()-cpu)
                .put("plugged",battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED,-1) ?: -1)
            for((i,key) in fields)row.put(key,if(latest[i].isFinite())latest[i] else JSONObject.NULL)
            samples.put(row)
            last=elapsed
            if(elapsed>=duration)stop("elapsed") else main.postDelayed(this,minOf(PERIOD.toLong(),duration-elapsed))
        }
        fun stop(end:String){
            if(!active)return
            reason=end
            main.removeCallbacks(this)
            main.removeCallbacks(leave)
            if(listening)c.unregisterReceiver(receiver)
            owner.clear()
        }
        fun report():JSONObject=JSONObject().put("schema",1).put("version",BuildConfig.VERSION_NAME)
            .put("manufacturer",Build.MANUFACTURER).put("model",Build.MODEL).put("api",Build.VERSION.SDK_INT)
            .put("environment",if(Build.HARDWARE.startsWith("ranchu")||Build.MODEL.contains("sdk",true)||
                Build.FINGERPRINT.startsWith("generic"))"emulator" else "unverified_device")
            .put("initial_brightness_setting",baselineBrightness).put("initial_refresh_hz",hz ?: JSONObject.NULL)
            .put("start_unix_ms",epoch).put("target_ms",duration).put("interval_ms",PERIOD)
            .put("state",reason).put("source","Android BatteryManager and ACTION_BATTERY_CHANGED, ActivityManager, Process")
            .put("calibrated",false).put("scope","whole device battery, positive W = discharge; process CPU is cumulative")
            .put("samples",samples)
        fun summary(a:Activity):String {
            val title=if(active)R.string.trust_active else if(reason=="elapsed")R.string.trust_finished else R.string.trust_stopped
            return a.getString(title)+" · "+(duration/60000)+" min\n"+
                a.getString(R.string.trust_samples,samples.length(),last/1000,PulseBoard.value(27,latest[27]))+
                "\n"+listOf(2,3,14,15).joinToString("   "){PulseBoard.value(it,latest[it])}
        }
    }
    @JvmStatic fun show(a:Activity){
        val b=Desk.line(a,false)
        Desk.pad(b,20,10)
        b.tag="trust.field"
        Ui.text(b,a.getString(R.string.trust_field_note),14)
        Ui.text(b,a.getString(R.string.trust_partial),14)
        val dialog=AlertDialog.Builder(a).setTitle(R.string.trust_field)
            .setView(ScrollView(a).apply{addView(b)}).setPositiveButton(android.R.string.ok,null).create()
        val r=run
        if(r==null) {
            for(minutes in listOf(1,30,60)){
                Ui.button(b,a.getString(R.string.trust_start,minutes)){
                    if(run!=null)return@button
                    owner=WeakReference(a)
                    val next=Run(a.applicationContext,minutes*60000L)
                    run=next
                    resume(a)
                    next.begin()
                    dialog.dismiss()
                    show(a)
                }.tag="trust.begin."+minutes
            }
        }else{
            val summary=Ui.text(b,r.summary(a),16)
            if(r.active){
                val tick=object:Runnable {
                    override fun run(){
                        if(!dialog.isShowing || a.isDestroyed || a.isFinishing)return
                        if(!r.active){dialog.dismiss();show(a);return}
                        summary.text=r.summary(a)
                        main.postDelayed(this,1000)
                    }
                }
                main.postDelayed(tick,1000)

                Ui.button(b,a.getString(R.string.trust_end)){
                    r.stop("manual");dialog.dismiss();show(a)
                }.tag="trust.stop"
            }else{
                Ui.button(b,a.getString(R.string.trust_export)){
                    try {
                        a.startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/json").putExtra(Intent.EXTRA_TITLE,"Modify-check-"+System.currentTimeMillis()+".json"),EXPORT)
                    }catch(_:ActivityNotFoundException){Toast.makeText(a,R.string.trust_failed,Toast.LENGTH_LONG).show()}
                }.tag="trust.export"
                Desk.secondary(Ui.button(b,a.getString(R.string.trust_clear)){
                    SearchPicker.present(a,AlertDialog.Builder(a).setMessage(R.string.trust_reset)
                        .setNegativeButton(android.R.string.cancel,null)
                        .setPositiveButton(android.R.string.ok){_,_->run=null;dialog.dismiss();show(a)}.create(),false)
                })
            }
        }
        SearchPicker.present(a,dialog,false)
    }
    @JvmStatic fun snapshot():JSONObject? = run?.report()
    @JvmStatic fun save(a:Activity,data:Intent?){
        val r=run
        val uri=data?.data
        val c=a.applicationContext
        Shell.background {
            val ok=try {
                require(r!=null && !r.active && uri?.scheme=="content")
                val out=requireNotNull(c.contentResolver.openOutputStream(requireNotNull(uri),"wt"))
                out.bufferedWriter().use{it.write(r.report().toString(2))}
                true
            }catch(_:Exception){false}
            Shell.ui {Toast.makeText(c,if(ok)R.string.trust_saved else R.string.trust_failed,Toast.LENGTH_LONG).show()}
        }
    }
}
