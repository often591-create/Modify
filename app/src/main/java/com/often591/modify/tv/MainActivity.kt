package com.often591.modify.tv

import com.often591.modify.R

import android.app.Activity
import android.app.AlertDialog
import android.app.ProgressDialog
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.often591.modify.tv.Ui.ask
import com.often591.modify.tv.Ui.card
import com.often591.modify.tv.Ui.dp
import com.often591.modify.tv.Ui.fitSystemBars
import com.often591.modify.tv.Ui.text
import com.often591.modify.tv.core.CompanionClient
import com.often591.modify.tv.core.GoogleTvPairing
import kotlin.concurrent.thread

@Suppress("DEPRECATION")
class MainActivity : Activity() {
    private lateinit var savedList: LinearLayout
    private lateinit var foundList: LinearLayout
    private lateinit var irList: LinearLayout
    private val found = LinkedHashMap<String, Found>()
    private var discovery: Discovery? = null
    private var queued = false
    private val beginDiscovery = Runnable {
        if (queued) {
            queued = false
            discovery = Discovery(this, ::onFound).also { it.start() }
            foundList.postDelayed(finishScan, 20000)
        }
    }
    private val finishScan = Runnable {
        discovery?.stop()
        discovery = null
        refreshFound(DeviceStore.all(this))
    }


    private val scheduleDiscovery = Runnable { if (queued) foundList.post(beginDiscovery) }

    private fun scan() {
        foundList.removeCallbacks(scheduleDiscovery)
        foundList.removeCallbacks(beginDiscovery)
        foundList.removeCallbacks(finishScan)
        discovery?.stop()
        found.clear()
        discovery = null
        queued = true
        refresh()
        // Start after the next traversal so service lookups do not delay the controls.
        foundList.postOnAnimation(scheduleDiscovery)
    }
    private var progress: ProgressDialog? = null
    private val labels by lazy { getSharedPreferences("remote_labels", MODE_PRIVATE) }

    private fun title(id: String, name: String): String {
        val prefix = if (labels.getBoolean("pin_$id", false)) "★ " else ""
        val room = labels.getString("room_$id", null)
        return prefix + (if(room.isNullOrBlank()) "" else "[$room] ") + labels.getString("alias_$id", name)
    }

    private fun manage(id: String, name: String, remove: () -> Unit) {
        val pinned = labels.getBoolean("pin_$id", false)
        val choices = arrayOf(getString(R.string.remote_ui_alias), if (pinned) getString(R.string.remote_ui_unpin) else getString(R.string.remote_ui_pin), getString(com.often591.modify.R.string.tv_room), getString(R.string.remote_ui_manage))
        AlertDialog.Builder(this).setTitle(title(id, name)).setItems(choices) { _, which ->
            when (which) {
                0 -> {
                    val field = android.widget.EditText(this).apply {
                        setSingleLine(true)
                        filters = arrayOf(android.text.InputFilter.LengthFilter(36))
                        hint = name
                        setText(labels.getString("alias_$id", ""))
                    }
                    AlertDialog.Builder(this).setTitle(getString(R.string.remote_ui_local)).setView(field)
                        .setPositiveButton(getString(R.string.remote_ui_save)) { _, _ ->
                            val alias = field.text.toString().trim().ifEmpty { null }
                            labels.edit().putString("alias_$id", alias).apply()
                            refresh()
                        }.setNegativeButton(getString(R.string.remote_ui_cancel), null).show()
                }
                1 -> { labels.edit().putBoolean("pin_$id", !pinned).apply(); refresh() }
                2 -> {
                    val input = android.widget.EditText(this).apply {
                        setSingleLine(true)
                        filters = arrayOf(android.text.InputFilter.LengthFilter(24))
                        setText(labels.getString("room_$id", ""))
                    }
                    AlertDialog.Builder(this).setTitle(com.often591.modify.R.string.tv_room_set).setView(input)
                        .setPositiveButton(android.R.string.ok) { _,_ ->
                            val room=input.text.toString().trim().ifEmpty { null }
                            labels.edit().putString("room_$id",room).apply()
                            refresh()
                        }.setNegativeButton(android.R.string.cancel,null).show()
                }
                else -> remove()
            }
        }.show()
    }
    private fun forgetLabel(id: String) {
        labels.edit().remove("alias_$id").remove("pin_$id").remove("room_$id").apply()
    }
    private fun inspectIr() {
        val samples = listOf(IrKind.SONY_TV, IrKind.ONKYO_AMP).flatMap { kind ->
            val layout = IrLayouts.of(kind)
            (listOf(IrKey(getString(R.string.remote_power_key), layout.power),
                IrKey("▲",layout.up),IrKey("▼",layout.down),IrKey("◀",layout.left),
                IrKey("▶",layout.right),IrKey("OK",layout.ok)) + layout.rows.flatten())
                .map { Pair(kind.name+" · "+it.label,it.signal) }
        }
        val ranges = try {
            val manager = getSystemService(android.hardware.ConsumerIrManager::class.java)
            if (manager?.hasIrEmitter()==true) manager.carrierFrequencies?.toList().orEmpty() else emptyList()
        } catch (_: RuntimeException) { emptyList() }
        com.often591.modify.SearchPicker.show(this,R.string.depth_ir,samples.map { it.first }) { index ->
            val (name,signal)=samples[index]
            val train=com.often591.modify.PulseTrain(signal.pattern)
            val summary=buildString {
                append(getString(R.string.depth_ir_note)).append("\n")
                if(ranges.isEmpty())append(getString(R.string.remote_ui_missing))
                for(range in ranges){
                    val ok=com.often591.modify.PulseTrain.supported(signal.frequency,range.minFrequency,range.maxFrequency)
                    append(if(ok)"✓ " else "× ").append(range.minFrequency).append("–").append(range.maxFrequency).append(" Hz\n")
                }
                append("\n\n").append(signal.frequency).append(" Hz · n ").append(signal.pattern.size)
                append("\nΣ ").append(train.total).append(" μs · ON ").append(train.on).append(" μs")
                append("\nOFF ").append(train.total-train.on).append(" μs · ON ")
                    .append(java.lang.String.format(java.util.Locale.ROOT,"%.2f%%",100.0*train.on/train.total))
                append("\nmin / max  ").append(train.shortest).append(" / ").append(train.longest).append(" μs")
                append("\n\nON / OFF (μs)\n")
                signal.pattern.toList().chunked(2).forEachIndexed { i,p -> append(i+1).append("   ").append(p.joinToString(" / ")).append("\n") }
            }
            com.often591.modify.SearchPicker.owned(this,AlertDialog.Builder(this).setTitle(name).setMessage(summary).setPositiveButton(android.R.string.ok,null))
        }
    }

    private fun rooms(){
        val devices = DeviceStore.all(this)
        val infrared = IrStore.all(this)
        val ids = devices.map { it.id } + infrared.map { it.id }
        val entries = devices.map { title(it.id,it.name)+" · "+typeLabel(it.type)+" · "+it.host } +
            infrared.map { title(it.id,it.name)+" · IR" }
        val groups = ids.indices.groupBy { labels.getString("room_"+ids[it],null) }
        val keys = groups.keys.sortedBy { it ?: "\uffff" }
        val names=keys.map { (it ?: getString(com.often591.modify.R.string.tv_other_room))+" · "+groups.getValue(it).size }
        val heading=com.often591.modify.R.string.tv_room
        com.often591.modify.SearchPicker.show(this,heading,names){ n ->
            val group=groups.getValue(keys[n])
            com.often591.modify.SearchPicker.show(this,heading,group.map { entries[it] }) { pos ->
                val i=group[pos]
                if(i<devices.size) open(devices[i]) else openIr(infrared[i-devices.size])
            }
        }
    }

    private fun actionButton() = Button(this, null, 0).apply {
        gravity = android.view.Gravity.CENTER
        isFocusable = true
        minimumHeight = dp(50)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        textSize = 15f
        setTextColor(Ui.TEXT)
        background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(Ui.KEY_PRESSED),
            Ui.rounded(Ui.KEY, dp(12).toFloat()), null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        // Start loading both preference files while building the remote controls.
        DeviceStore.prepare(this)
        IrStore.prepare(this)
        window.statusBarColor = Ui.BG
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(18), dp(24))
        }
        com.often591.modify.ToolFinder.bar(this,root,R.string.remote_ui_title)
        root.addView(text(getString(R.string.remote_ui_same_wifi), 13f, Ui.SUB).apply { setPadding(0, dp(4), 0, dp(18)) })

        root.addView(text(getString(R.string.remote_ui_saved), 15f, Ui.SUB).apply { setPadding(0, 0, 0, dp(8)) })
        root.addView(actionButton().apply {
            setText(com.often591.modify.R.string.pick_remote)
            setOnClickListener {
                val wifi = DeviceStore.all(this@MainActivity)
                val ir = IrStore.all(this@MainActivity)
                val names = wifi.map { title(it.id,it.name)+" · "+it.name+" · "+it.host+" · "+typeLabel(it.type) } +
                    ir.map { title(it.id,it.name)+" · "+it.name+" · IR" }
                com.often591.modify.SearchPicker.show(this@MainActivity,com.often591.modify.R.string.pick_remote,names) { index ->
                    if(index<wifi.size) open(wifi[index]) else openIr(ir[index-wifi.size])
                }
            }
        })
        root.addView(actionButton().apply {
            setText(com.often591.modify.R.string.tv_room)
            setOnClickListener { rooms() }
        })
        root.addView(actionButton().apply {
            setText(R.string.depth_ir)
            setOnClickListener { inspectIr() }
        })
        savedList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(savedList)

        root.addView(text(getString(R.string.remote_ui_near), 15f, Ui.SUB).apply { setPadding(0, dp(14), 0, dp(8)) })
        foundList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(foundList)

        root.addView(actionButton().apply {
            text = getString(R.string.remote_ui_manual)
            setOnClickListener { manualAdd() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })

        root.addView(text(getString(R.string.remote_ui_infrared), 15f, Ui.SUB).apply { setPadding(0, dp(26), 0, dp(8)) })
        irList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(irList)
        root.addView(actionButton().apply {
            text = getString(R.string.remote_ui_add_ir)
            setOnClickListener { addIr() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })

        val scroll = ScrollView(this).apply {
            isScrollbarFadingEnabled = false
            setBackgroundColor(Ui.BG)
            addView(root)
        }
        scroll.fitSystemBars()
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        scan()
    }

    override fun onPause() {
        super.onPause()
        queued = false
        foundList.removeCallbacks(scheduleDiscovery)
        foundList.removeCallbacks(beginDiscovery)
        foundList.removeCallbacks(finishScan)
        discovery?.stop()
        discovery = null
    }

    private fun typeLabel(t: TvType) = if (t == TvType.APPLE) "Apple TV" else getString(R.string.remote_ui_google)

    private fun onFound(f: Found) {
        // A saved TV may have a new IP address: update it silently.
        val devices = DeviceStore.all(this)
        val saved = devices.firstOrNull { it.type == f.type && it.name == f.name }
        if (saved != null) {
            if (saved.host != f.host || saved.port != f.port) {
                saved.host = f.host; saved.port = f.port
                DeviceStore.save(this, saved)
                refresh()
            }
            return
        }
        val key = "${f.type}/${f.name}"
        if (found.put(key, f) == f) return
        refreshFound(devices)
    }

    private fun refresh() {
        refreshIr()
        savedList.removeAllViews()
        val devices = DeviceStore.all(this)
        if (devices.isEmpty()) savedList.addView(text(getString(R.string.remote_ui_empty), 14f, Ui.SUB))
        if (devices.isNotEmpty()) savedList.addView(text(getString(R.string.remote_ui_hold), 13f, Ui.SUB))
        for (d in devices.sortedByDescending { labels.getBoolean("pin_${it.id}", false) }) {
            val sub = typeLabel(d.type) + " · " + d.host + if (d.paired) "" else " · " + getString(R.string.remote_ui_unpaired)
            savedList.addView(card(title(d.id, d.name), sub, { open(d) }, { manage(d.id, d.name) { confirmDelete(d) } }))
        }
        refreshFound(devices)
    }

    private fun refreshFound(devices: List<Device>) {
        foundList.removeAllViews()
        val list = if (found.isEmpty() || devices.isEmpty()) found.values else {
            val names = devices.map { "${it.type}/${it.name}" }.toSet()
            found.filterKeys { it !in names }.values
        }
        if (!queued && discovery == null) foundList.addView(Button(this).apply {
            setText(R.string.remote_rescan)
            tag = "remote.rescan"
            setOnClickListener { scan() }
        }) else if (list.isEmpty()) foundList.addView(text(getString(R.string.remote_ui_searching), 14f, Ui.SUB))
        for (f in list) {
            foundList.addView(card(f.name, typeLabel(f.type) + " · " + f.host + " · " + getString(R.string.remote_ui_pair_tap), {
                val d = Device.new(f.type, f.name, f.host, f.port)
                DeviceStore.save(this, d)
                refresh()
                pair(d)
            }))
        }
    }

    private fun refreshIr() {
        irList.removeAllViews()
        val list = IrStore.all(this)
        if (list.isEmpty()) irList.addView(text(getString(R.string.remote_ui_ir_empty), 14f, Ui.SUB))
        if (list.isNotEmpty()) irList.addView(text(getString(R.string.remote_ui_hold), 13f, Ui.SUB))
        for (d in list.sortedByDescending { labels.getBoolean("pin_${it.id}", false) }) {
            val sub = if (d.kind == IrKind.HITACHI_AC) getString(R.string.remote_ui_ac) + " · ${d.variant?.label?.substringBefore('（') ?: ""}" else getString(R.string.remote_ui_ir_title)
            irList.addView(card(title(d.id, d.name), sub, { openIr(d) }, { manage(d.id, d.name) { confirmDeleteIr(d) } }))
        }
    }

    private fun openIr(d: IrDevice) {
        val cls = if (d.kind == IrKind.HITACHI_AC) AcActivity::class.java else IrRemoteActivity::class.java
        startActivity(Intent(this, cls).putExtra("id", d.id))
    }

    private fun confirmDeleteIr(d: IrDevice) {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(getString(R.string.remote_ui_delete,d.name))
            .setPositiveButton(getString(R.string.remote_ui_remove)) { _, _ -> IrStore.delete(this, d.id); forgetLabel(d.id); refreshIr() }
            .setNegativeButton(getString(R.string.remote_ui_cancel), null)
            .show()
    }

    private fun addIr() {
        val blaster = IrBlaster(this)
        val ok = blaster.available
        blaster.close()
        if (!ok) {
            Toast.makeText(this, getString(R.string.remote_ui_no_ir), Toast.LENGTH_LONG).show()
            return
        }
        val kinds = IrKind.values()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(getString(R.string.remote_ui_new_ir))
            .setItems(kinds.map { it.label }.toTypedArray()) { _, which ->
                val kind = kinds[which]
                if (kind == IrKind.HITACHI_AC) testAcFormat(0)
                else {
                    val d = IrDevice.new(kind)
                    IrStore.save(this, d)
                    refreshIr()
                    openIr(d)
                }
            }
            .show()
    }

    /** Hitachi uses several IR formats: send "power on, cool 26°" in each until the A/C reacts. */
    private fun testAcFormat(index: Int) {
        val variants = com.often591.modify.tv.core.HitachiAc.Variant.values()
        if (index >= variants.size) {
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(getString(R.string.remote_ui_no_match))
                .setMessage(R.string.remote_ui_ac_help)
                .setPositiveButton(getString(R.string.remote_ui_retry)) { _, _ -> testAcFormat(0) }
                .setNegativeButton(getString(R.string.remote_ui_close), null)
                .show()
            return
        }
        val v = variants[index]
        val blaster = IrBlaster(this)
        val signal = com.often591.modify.tv.core.HitachiAc.signal(v, true, com.often591.modify.tv.core.HitachiAc.Mode.COOL, 26, com.often591.modify.tv.core.HitachiAc.Fan.AUTO)
        blaster.send(signal)
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(getString(R.string.remote_ui_trial,index+1,variants.size,v.label))
            .setMessage(R.string.remote_ui_ac_check)
            .setPositiveButton(getString(R.string.remote_ui_accept)) { _, _ ->
                blaster.close()
                val d = IrDevice.new(IrKind.HITACHI_AC, v).apply { power = true; temp = 26 }
                IrStore.save(this, d)
                refreshIr()
                openIr(d)
            }
            .setNeutralButton(getString(R.string.remote_ui_repeat)) { _, _ -> blaster.close(); testAcFormat(index) }
            .setNegativeButton(getString(R.string.remote_ui_next)) { _, _ -> blaster.close(); testAcFormat(index + 1) }
            .setCancelable(false)
            .show()
    }

    private fun confirmDelete(d: Device) {
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(getString(R.string.remote_ui_delete,d.name))
            .setMessage(getString(R.string.remote_ui_removed))
            .setPositiveButton(getString(R.string.remote_ui_remove)) { _, _ -> DeviceStore.delete(this, d.id); forgetLabel(d.id); refresh() }
            .setNegativeButton(getString(R.string.remote_ui_cancel), null)
        if (d.type == TvType.GOOGLE) dialog.setNeutralButton(getString(R.string.remote_ui_repair)) { _, _ -> pairGoogle(d) }
        dialog.show()
    }

    private fun manualAdd() {
        val types = arrayOf("Apple TV", getString(R.string.remote_ui_google))
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(getString(R.string.remote_ui_type))
            .setItems(types) { _, which ->
                val type = if (which == 0) TvType.APPLE else TvType.GOOGLE
                val hint = if (type == TvType.APPLE) getString(R.string.remote_ui_host_apple) else getString(R.string.remote_ui_host_google)
                ask(getString(R.string.remote_ui_address), hint, false, { raw ->
                    val s = raw.trim()
                    if (s.isEmpty()) return@ask
                    val host = s.substringBefore(':')
                    val port = s.substringAfter(':', "").toIntOrNull() ?: if (type == TvType.APPLE) 49153 else 6466
                    val d = Device.new(type, "${types[which]} ($host)", host, port)
                    DeviceStore.save(this, d)
                    refresh()
                    pair(d)
                })
            }
            .show()
    }

    private fun open(d: Device) {
        if (!d.paired) { pair(d); return }
        startActivity(Intent(this, RemoteActivity::class.java).putExtra("id", d.id))
    }

    private fun busy(msg: String?) {
        progress?.dismiss()
        progress = msg?.let { ProgressDialog.show(this, null, it, true, false) }
    }

    override fun onDestroy() {
        busy(null)
        super.onDestroy()
    }

    private fun fail(e: Throwable) = runOnUiThread {
        if (isFinishing || isDestroyed) return@runOnUiThread
        busy(null)
        Toast.makeText(this, e.message ?: e.javaClass.simpleName, Toast.LENGTH_LONG).show()
    }

    private fun pair(d: Device) = if (d.type == TvType.APPLE) pairApple(d) else pairGoogle(d)

    private fun paired(d: Device, creds: String) = runOnUiThread {
        if (isFinishing || isDestroyed) return@runOnUiThread
        busy(null)
        d.credentials = creds
        DeviceStore.save(this, d)
        Toast.makeText(this, getString(R.string.remote_ui_paired), Toast.LENGTH_SHORT).show()
        refresh()
        open(d)
    }

    private fun pairApple(d: Device) {
        busy(getString(R.string.remote_ui_target,d.name))
        thread {
            val c = CompanionClient(d.host, d.port, BcCrypto)
            try {
                c.startPairing()
            } catch (e: Exception) { c.close(); fail(e); return@thread }
            runOnUiThread {
                if (isFinishing || isDestroyed) { c.close(); return@runOnUiThread }
                busy(null)
                ask(getString(R.string.remote_ui_pin_apple), "PIN", true, { pin ->
                    busy(getString(R.string.remote_ui_pairing))
                    thread {
                        try {
                            val creds = c.finishPairing(pin, "Android 遙控器")
                            c.close()
                            paired(d, creds.serialize())
                        } catch (e: Exception) { c.close(); fail(e) }
                    }
                }, { c.close() })
            }
        }
    }

    private fun pairGoogle(d: Device) {
        busy(getString(R.string.remote_ui_target,d.name))
        thread {
            val p = try { GoogleTvPairing(d.host, IdentityStore.get(this)) }
                catch (e: Exception) { fail(e); return@thread }
            try { p.start("Android 遙控器") }
            catch (e: Exception) { p.close(); fail(e); return@thread }
            runOnUiThread {
                if (isFinishing || isDestroyed) { p.close(); return@runOnUiThread }
                busy(null)
                ask(getString(R.string.remote_ui_pin_google), getString(R.string.remote_ui_example), false, { code ->
                    busy(getString(R.string.remote_ui_pairing))
                    thread {
                        try {
                            paired(d, p.finish(code))
                        } catch (e: Exception) { p.close(); fail(e) }
                    }
                }, { p.close() })
            }
        }
    }
    fun measurePage(p: com.often591.modify.PageStats) {
        val devices = DeviceStore.all(this)
        val ir = IrStore.all(this)
        val names = devices.map { title(it.id,it.name) } + ir.map { title(it.id,it.name) }
        p.add(R.string.field_paired,names.size.toDouble())
        p.add("Wi-Fi",devices.size.toDouble(),"")
        p.add("IR",ir.size.toDouble(),"")
        p.add(R.string.field_foundtv,found.size.toDouble())
        p.add(R.string.field_names,(names.size-names.map { it.removePrefix("★ ").trim().lowercase() }.distinct().size).toDouble())
    }
}
