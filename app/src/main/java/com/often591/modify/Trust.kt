package com.often591.modify

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.widget.*
import com.often591.modify.Desk.*

internal object Trust {
    private fun body(a: Activity) = line(a,false).apply { pad(this,20,12) }
    private fun panelText(parent:LinearLayout, title:Int, message:Int) {
        val c=parent.context
        gap(parent,10)
        parent.addView(label(c,c.getString(title),16,ink(c),true))
        Ui.text(parent,c.getString(message),14)
    }
    private fun show(a:Activity,title:String,b:LinearLayout) {
        SearchPicker.present(a,AlertDialog.Builder(a).setTitle(title).setView(ScrollView(a).apply { addView(b) })
            .setPositiveButton(android.R.string.ok,null).create(),false)
    }
    @JvmStatic fun privacy(a:Activity) {
        val b=body(a)
        b.tag="trust.privacy"
        panelText(b,R.string.trust_net,R.string.trust_net_note)
        panelText(b,R.string.trust_apps,R.string.trust_apps_note)
        panelText(b,R.string.trust_loc,R.string.trust_loc_note)
        fun state(title:Int,ok:Boolean){
            val status=a.getString(if(ok) R.string.trust_allow else R.string.trust_deny)
            Ui.text(b,a.getString(title)+" · "+status,14)
        }
        fun granted(p:String)=a.checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED
        state(R.string.trust_fine,granted(android.Manifest.permission.ACCESS_FINE_LOCATION))
        if(Build.VERSION.SDK_INT>=31)state(R.string.trust_near,granted(android.Manifest.permission.BLUETOOTH_SCAN))
        panelText(b,R.string.trust_special,R.string.trust_special_note)
        state(R.string.trust_overlay,Settings.canDrawOverlays(a))
        Ui.button(b,a.getString(R.string.trust_settings)){
            try { a.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+a.packageName))) }
            catch(_:RuntimeException){ Toast.makeText(a,R.string.field_unready,Toast.LENGTH_SHORT).show() }
        }
        show(a,a.getString(R.string.trust_title),b)
    }

    @JvmStatic fun tip(m:Module):Int=when(m){
        Module.WORKBENCH -> R.string.trust_tip_workbench
        Module.INSTALL -> R.string.trust_tip_install
        Module.CONVERT -> R.string.trust_tip_convert
        Module.DOWNLOAD -> R.string.trust_tip_download
        Module.INTEGRITY -> R.string.trust_tip_integrity
        Module.PHOTO_GRADE -> R.string.trust_tip_photo_grade
        Module.NETWORK -> R.string.trust_tip_network
        Module.BLUETOOTH -> R.string.trust_tip_bluetooth
        Module.BUG_REPORT -> R.string.trust_tip_bug_report
        Module.TV_REMOTE -> R.string.trust_tip_tv_remote
        Module.CLOCK -> R.string.trust_tip_clock
        Module.CAPABILITIES -> R.string.trust_tip_capabilities
        Module.APPS -> R.string.trust_tip_apps
        Module.MONITOR -> R.string.trust_tip_monitor
        Module.FILES -> R.string.trust_tip_files
        Module.HISTORY -> R.string.trust_tip_history
        Module.RECYCLE -> R.string.trust_tip_recycle
        Module.PRELOADED -> R.string.trust_tip_preloaded
        Module.ADB_HOST -> R.string.trust_tip_adb_host
    }
    @JvmStatic fun help(a:Activity,m:Module) {
        val b=body(a)
        b.tag="trust.help."+m.name
        b.addView(icon(a,m.icon,blue(a)),lp(dp(a,40),dp(a,40)))
        val steps=a.resources.getStringArray(R.array.page_checks)[m.ordinal].split('|')
        val status=Ui.text(b,"",15)
        val ready=mutableListOf<CheckBox>()
        fun refresh(){ status.text=a.getString(R.string.page_check,ready.count { it.isChecked },steps.size) }
        steps.forEach { step ->
            val row=CheckBox(a)
            row.text=step
            row.minHeight=dp(a,48)
            row.setOnCheckedChangeListener { _,_->refresh() }
            ready.add(row)
            b.addView(row)
        }
        refresh()
        Ui.text(b,a.getString(tip(m)),16)
        val actions=ToolFinder.scan(a).filter { it.target.isEnabled }
        val picker=Ui.button(b,a.getString(R.string.field_find)+"  ·  "+actions.size) {}
        picker.isEnabled=actions.isNotEmpty()
        if(actions.isEmpty()) Ui.text(b,a.getString(R.string.field_unready),14)
        if(m.advanced) Ui.text(b,a.getString(R.string.start_lock),14)
        if(m==Module.MONITOR)Ui.text(b,a.getString(R.string.trust_note),14)
        Ui.text(b,a.getString(R.string.trust_units),14)
        secondary(Ui.button(b,a.getString(R.string.trust_title)){privacy(a)})
        val dialog=AlertDialog.Builder(a).setTitle(m.title(a)).setView(ScrollView(a).apply { addView(b) })
            .setPositiveButton(android.R.string.ok,null).create()
        picker.setOnClickListener {
            dialog.dismiss()
            SearchPicker.show(a,R.string.field_find,actions.map { it.label }) { i -> ToolFinder.highlight(a,actions[i]) }
        }
        SearchPicker.present(a,dialog,false)
    }

    @JvmStatic fun source(c:Context,id:Int):String {
        val title=when(id){
            in 4..7 -> R.string.trust_local
            in 12..17,22,in 27..29 -> R.string.trust_power
            in 18..21,in 23..26 -> R.string.trust_surface
            else -> return ""
        }
        return c.getString(title)+" · "+c.getString(R.string.trust_uncal)
    }

    class Steps(private val host:Activity, parent:LinearLayout) {
        private val box=line(host,false).apply { tag="trust.steps";parent.addView(this,lp(-1,-2)) }
        private val titles=intArrayOf(R.string.trust_install,R.string.trust_launch,R.string.trust_authorize,R.string.trust_verify)
        private val rows=ArrayList<TextView>()
        private val detail:TextView
        init {
            box.addView(label(host,host.getString(R.string.trust_steps),16,ink(host),true))
            val icons=intArrayOf(R.drawable.desk_download,R.drawable.desk_settings,R.drawable.desk_apps,R.drawable.desk_monitor)
            titles.forEachIndexed { idx,t ->
                val bar=line(host,true)
                bar.gravity=Gravity.CENTER_VERTICAL
                pad(bar,6,6)
                bar.addView(icon(host,icons[idx],blue(host)),lp(dp(host,22),dp(host,22)))
                gap(bar,10)
                val v=label(host,host.getString(t),15,ink(host),true)
                rows.add(v)
                bar.addView(v,flex())
                box.addView(bar,lp(-1,-2))
            }
            detail=Ui.text(box,"",14)
        }
        fun update(installed:Boolean,running:Boolean,authorized:Boolean,ready:Boolean) {
            val current=when {ready->4;authorized->3;running->2;installed->1;else->0}
            rows.forEachIndexed { i,v ->
                v.text=(when { i<current->"✓";i==current->"▶";else->(i+1).toString() })+"  "+host.getString(titles[i])
                v.setTextColor(if(i==current)blue(host) else ink(host))
            }
            detail.tag="trust.step."+current
            detail.setText(when(current){
                0->R.string.trust_install_note
                1->if(Build.VERSION.SDK_INT>=30)R.string.trust_launch_note else R.string.trust_old
                2->R.string.trust_authorize_note
                3->R.string.trust_verify_note
                else->R.string.trust_done
            })
        }
    }
}
