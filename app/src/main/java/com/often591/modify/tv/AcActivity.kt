package com.often591.modify.tv

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.often591.modify.tv.Ui.dp
import com.often591.modify.tv.Ui.fitSystemBars
import com.often591.modify.tv.Ui.text
import com.often591.modify.tv.core.HitachiAc
import com.often591.modify.tv.core.HitachiAc.Fan
import com.often591.modify.tv.core.HitachiAc.Mode

/** Air-conditioner remote. Every press sends the whole state, like the real remote. */
class AcActivity : Activity() {
    private lateinit var blaster: IrBlaster
    private lateinit var device: IrDevice
    private lateinit var variant: HitachiAc.Variant
    private lateinit var tempView: TextView
    private lateinit var status: TextView
    private val modeViews = HashMap<Mode, TextView>()
    private val fanViews = HashMap<Fan, TextView>()

    private fun modeLabel(m: Mode) = when (m) {
        Mode.COOL -> "冷气"; Mode.DRY -> "除湿"; Mode.FAN -> "送风"; Mode.HEAT -> "暖气"; Mode.AUTO -> "自动"
    }

    private fun fanLabel(f: Fan) = when (f) {
        Fan.AUTO -> "自动"; Fan.QUIET -> "静音"; Fan.LOW -> "弱"; Fan.MEDIUM -> "中"; Fan.HIGH -> "强"; Fan.MAX -> "最强"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = IrStore.get(this, intent.getStringExtra("id") ?: "")
        if (d?.variant == null) { finish(); return }
        device = d
        variant = d.variant!!
        window.statusBarColor = Ui.BG
        blaster = IrBlaster(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Ui.BG)
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        root.fitSystemBars()

        root.addView(text(device.name, 20f, bold = true), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        status = text("", 13f, Ui.SUB)
        root.addView(status, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        root.addView(body, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // Temperature row: − 26° +
        val tempRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        tempRow.addView(round("−", 72, 30f) { changeTemp(-1) })
        tempView = text("", 64f, bold = true).apply { gravity = Gravity.CENTER }
        tempRow.addView(tempView, LinearLayout.LayoutParams(dp(170), LinearLayout.LayoutParams.WRAP_CONTENT))
        tempRow.addView(round("+", 72, 30f) { changeTemp(1) })
        body.addView(tempRow)

        // Power on / off
        val powerRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        powerRow.addView(pill("开机", Ui.ACCENT) { device.power = true; apply() }, weightParams())
        powerRow.addView(pill("关机", Ui.RED) { device.power = false; apply() }, weightParams())
        body.addView(powerRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(28) })

        body.addView(text("模式", 14f, Ui.SUB).apply { setPadding(dp(4), dp(24), 0, dp(6)) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (m in HitachiAc.modes(variant)) {
            val v = pill(modeLabel(m), Ui.KEY) { device.mode = m; apply() }
            modeViews[m] = v
            modeRow.addView(v, weightParams())
        }
        body.addView(modeRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        body.addView(text("风速", 14f, Ui.SUB).apply { setPadding(dp(4), dp(18), 0, dp(6)) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val fanRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (f in HitachiAc.fans(variant)) {
            val v = pill(fanLabel(f), Ui.KEY) { device.fan = f; apply() }
            fanViews[f] = v
            fanRow.addView(v, weightParams())
        }
        body.addView(fanRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        body.addView(text("手机顶部对准冷气。每次操作都会把全部设置一起发送。", 12f, Ui.SUB).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(28), 0, 0)
        })

        setContentView(root)
        if (!blaster.available) status.text = "这台手机没有红外发射器"
        refresh(sent = false)
    }

    private fun weightParams() = LinearLayout.LayoutParams(0, dp(48), 1f).apply { leftMargin = dp(4); rightMargin = dp(4) }

    private fun changeTemp(delta: Int) {
        device.temp = (device.temp + delta).coerceIn(HitachiAc.MIN_TEMP, HitachiAc.maxTemp(variant))
        apply()
    }

    /** Saves and sends the current state (a real Hitachi remote also sends everything on every press). */
    private fun apply() {
        if (device.mode !in HitachiAc.modes(variant)) device.mode = Mode.COOL
        if (device.fan !in HitachiAc.fans(variant)) device.fan = Fan.AUTO
        IrStore.save(this, device)
        blaster.send(HitachiAc.signal(variant, device.power, device.mode, device.temp, device.fan))
        refresh(sent = true)
    }

    private fun refresh(sent: Boolean) {
        tempView.text = if (device.mode == Mode.AUTO && variant == HitachiAc.Variant.AC296) "自动" else "${device.temp}°"
        modeViews.forEach { (m, v) -> (v.background as android.graphics.drawable.GradientDrawable).setColor(if (m == device.mode) Ui.ACCENT else Ui.KEY) }
        fanViews.forEach { (f, v) -> (v.background as android.graphics.drawable.GradientDrawable).setColor(if (f == device.fan) Ui.ACCENT else Ui.KEY) }
        if (blaster.available) {
            val state = if (device.power) "运行中" else "已关机"
            status.text = if (sent) "$state · 已发送" else "$state（这是手机上次发送的状态）"
        }
    }

    private fun round(label: String, sizeDp: Int, size: Float, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = size
        setTextColor(Ui.TEXT)
        gravity = Gravity.CENTER
        background = Ui.rounded(Ui.KEY, 0f, oval = true)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        width = dp(sizeDp); height = dp(sizeDp)
        setOnClickListener { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); onClick() }
    }

    private fun pill(label: String, color: Int, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 16f
        setTextColor(Ui.TEXT)
        gravity = Gravity.CENTER
        background = Ui.rounded(color, dp(24).toFloat())
        setOnClickListener { v: View -> v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); onClick() }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::blaster.isInitialized) blaster.close()
    }
}
