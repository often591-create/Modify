package com.often591.modify.tv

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
    private var progress: ProgressDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(18), dp(24))
        }
        root.addView(text("电视遥控器", 28f, bold = true))
        root.addView(text("手机和电视需连接同一个 Wi-Fi", 13f, Ui.SUB).apply { setPadding(0, dp(4), 0, dp(18)) })

        root.addView(text("我的电视", 15f, Ui.SUB).apply { setPadding(0, 0, 0, dp(8)) })
        savedList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(savedList)

        root.addView(text("附近发现", 15f, Ui.SUB).apply { setPadding(0, dp(14), 0, dp(8)) })
        foundList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(foundList)

        root.addView(Button(this).apply {
            text = "手动输入 IP 添加"
            setTextColor(Ui.TEXT)
            background = Ui.rounded(Ui.KEY, dp(12).toFloat())
            setOnClickListener { manualAdd() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(50)).apply { topMargin = dp(16) })

        root.addView(text("红外遥控（手机红外发射器）", 15f, Ui.SUB).apply { setPadding(0, dp(26), 0, dp(8)) })
        irList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(irList)
        root.addView(Button(this).apply {
            text = "添加红外设备（电视 / 扩大机 / 冷气）"
            setTextColor(Ui.TEXT)
            background = Ui.rounded(Ui.KEY, dp(12).toFloat())
            setOnClickListener { addIr() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(50)).apply { topMargin = dp(6) })

        val scroll = ScrollView(this).apply { setBackgroundColor(Ui.BG); addView(root) }
        scroll.fitSystemBars()
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        refresh()
        discovery = Discovery(this) { f -> onFound(f) }.also { it.start() }
    }

    override fun onPause() {
        super.onPause()
        discovery?.stop()
        discovery = null
    }

    private fun typeLabel(t: TvType) = if (t == TvType.APPLE) "Apple TV" else "小米 / Google TV"

    private fun onFound(f: Found) {
        // A saved TV may have a new IP address: update it silently.
        val saved = DeviceStore.all(this).firstOrNull { it.type == f.type && it.name == f.name }
        if (saved != null) {
            if (saved.host != f.host || saved.port != f.port) {
                saved.host = f.host; saved.port = f.port
                DeviceStore.save(this, saved)
            }
            return
        }
        found["${f.type}/${f.name}"] = f
        refresh()
    }

    private fun refresh() {
        refreshIr()
        savedList.removeAllViews()
        val devices = DeviceStore.all(this)
        if (devices.isEmpty()) savedList.addView(text("还没有添加电视", 14f, Ui.SUB))
        for (d in devices) {
            val sub = typeLabel(d.type) + " · " + d.host + if (d.paired) "" else " · 未配对"
            savedList.addView(card(d.name, sub, { open(d) }, { confirmDelete(d) }))
        }
        foundList.removeAllViews()
        val names = devices.map { "${it.type}/${it.name}" }.toSet()
        val list = found.filterKeys { it !in names }.values
        if (list.isEmpty()) foundList.addView(text("正在搜索…", 14f, Ui.SUB))
        for (f in list) {
            foundList.addView(card(f.name, typeLabel(f.type) + " · " + f.host + " · 点击配对", {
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
        if (list.isEmpty()) irList.addView(text("还没有添加红外设备", 14f, Ui.SUB))
        for (d in list) {
            val sub = if (d.kind == IrKind.HITACHI_AC) "冷气 · ${d.variant?.label?.substringBefore('（') ?: ""}" else "红外遥控"
            irList.addView(card(d.name, sub, { openIr(d) }, { confirmDeleteIr(d) }))
        }
    }

    private fun openIr(d: IrDevice) {
        val cls = if (d.kind == IrKind.HITACHI_AC) AcActivity::class.java else IrRemoteActivity::class.java
        startActivity(Intent(this, cls).putExtra("id", d.id))
    }

    private fun confirmDeleteIr(d: IrDevice) {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("删除「${d.name}」？")
            .setPositiveButton("删除") { _, _ -> IrStore.delete(this, d.id); refreshIr() }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun addIr() {
        val blaster = IrBlaster(this)
        val ok = blaster.available
        blaster.close()
        if (!ok) {
            Toast.makeText(this, "这台手机没有红外发射器，或系统不允许使用", Toast.LENGTH_LONG).show()
            return
        }
        val kinds = IrKind.values()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("添加红外设备")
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
                .setTitle("四种格式都没有反应")
                .setMessage("请确认手机顶部对准冷气、距离 3 米内。也可以把冷气遥控器的照片（正面和电池盖里的型号）发给开发者，以便加入对应格式。")
                .setPositiveButton("从头再试") { _, _ -> testAcFormat(0) }
                .setNegativeButton("关闭", null)
                .show()
            return
        }
        val v = variants[index]
        val blaster = IrBlaster(this)
        val signal = com.often591.modify.tv.core.HitachiAc.signal(v, true, com.often591.modify.tv.core.HitachiAc.Mode.COOL, 26, com.often591.modify.tv.core.HitachiAc.Fan.AUTO)
        blaster.send(signal)
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("测试 ${index + 1}/${variants.size}：${v.label}")
            .setMessage("已用手机顶部发送「开机 · 冷气 26°」。\n\n冷气有没有「哔」一声或开始运转？")
            .setPositiveButton("有反应，用这个") { _, _ ->
                blaster.close()
                val d = IrDevice.new(IrKind.HITACHI_AC, v).apply { power = true; temp = 26 }
                IrStore.save(this, d)
                refreshIr()
                openIr(d)
            }
            .setNeutralButton("再发一次") { _, _ -> blaster.close(); testAcFormat(index) }
            .setNegativeButton("没反应，下一个") { _, _ -> blaster.close(); testAcFormat(index + 1) }
            .setCancelable(false)
            .show()
    }

    private fun confirmDelete(d: Device) {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("删除「${d.name}」？")
            .setMessage("删除后需要重新配对。")
            .setPositiveButton("删除") { _, _ -> DeviceStore.delete(this, d.id); refresh() }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun manualAdd() {
        val types = arrayOf("Apple TV", "小米 / Google TV")
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("电视类型")
            .setItems(types) { _, which ->
                val type = if (which == 0) TvType.APPLE else TvType.GOOGLE
                val hint = if (type == TvType.APPLE) "例如 192.168.1.20（端口默认 49153）" else "例如 192.168.1.30"
                ask("输入电视的 IP 地址", hint, false, { raw ->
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

    private fun fail(e: Throwable) = runOnUiThread {
        busy(null)
        Toast.makeText(this, e.message ?: e.javaClass.simpleName, Toast.LENGTH_LONG).show()
    }

    private fun pair(d: Device) = if (d.type == TvType.APPLE) pairApple(d) else pairGoogle(d)

    private fun paired(d: Device, creds: String) = runOnUiThread {
        busy(null)
        d.credentials = creds
        DeviceStore.save(this, d)
        Toast.makeText(this, "配对成功", Toast.LENGTH_SHORT).show()
        refresh()
        open(d)
    }

    private fun pairApple(d: Device) {
        busy("正在连接 ${d.name}…")
        thread {
            val c = CompanionClient(d.host, d.port, BcCrypto)
            try {
                c.startPairing()
            } catch (e: Exception) { c.close(); fail(e); return@thread }
            runOnUiThread {
                busy(null)
                ask("输入 Apple TV 屏幕上的 4 位 PIN", "PIN", true, { pin ->
                    busy("正在配对…")
                    thread {
                        try {
                            val creds = c.finishPairing(pin, "Android 遥控器")
                            c.close()
                            paired(d, creds.serialize())
                        } catch (e: Exception) { c.close(); fail(e) }
                    }
                }, { c.close() })
            }
        }
    }

    private fun pairGoogle(d: Device) {
        busy("正在连接 ${d.name}…")
        thread {
            val p: GoogleTvPairing
            try {
                p = GoogleTvPairing(d.host, IdentityStore.get(this))
                p.start("Android 遥控器")
            } catch (e: Exception) { fail(e); return@thread }
            runOnUiThread {
                busy(null)
                ask("输入电视屏幕上的 6 位配对码", "例如 1A2B3C", false, { code ->
                    busy("正在配对…")
                    thread {
                        try {
                            p.finish(code)
                            paired(d, "ok")
                        } catch (e: Exception) { p.close(); fail(e) }
                    }
                }, { p.close() })
            }
        }
    }
}
