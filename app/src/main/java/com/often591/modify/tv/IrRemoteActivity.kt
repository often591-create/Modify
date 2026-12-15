package com.often591.modify.tv

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.often591.modify.tv.Ui.dp
import com.often591.modify.tv.Ui.fitSystemBars
import com.often591.modify.tv.Ui.text
import com.often591.modify.tv.core.IrSignal

/** Remote screen for IR TVs and amplifiers (Sony TV, Onkyo receiver). */
class IrRemoteActivity : Activity() {
    private lateinit var blaster: IrBlaster
    private val handler = Handler(Looper.getMainLooper())
    private var layout: IrLayouts.Layout? = null
    private var volUp: IrSignal? = null
    private var volDown: IrSignal? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val device = IrStore.get(this, intent.getStringExtra("id") ?: "")
        if (device == null) { finish(); return }
        window.statusBarColor = Ui.BG
        blaster = IrBlaster(this)
        val l = IrLayouts.of(device.kind)
        layout = l
        volUp = l.rows.flatten().firstOrNull { it.label == "音量+" }?.signal
        volDown = l.rows.flatten().firstOrNull { it.label == "音量−" }?.signal

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Ui.BG)
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        root.fitSystemBars()

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(text(device.name, 20f, bold = true))
        titles.addView(text(if (blaster.available) "紅外 · 手機頂部對準裝置" else "這臺手機沒有紅外發射器", 13f, Ui.SUB))
        header.addView(titles, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(key("", l.power, 56, Ui.RED, 20f, power = true))
        root.addView(header, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        root.addView(body, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val padSize = dp(250)
        val pad = FrameLayout(this).apply { background = Ui.rounded(Ui.CARD, 0f, oval = true) }
        fun place(v: View, g: Int) =
            pad.addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, g))
        place(key("▲", l.up, 72, Ui.CARD, 22f, repeat = true), Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        place(key("▼", l.down, 72, Ui.CARD, 22f, repeat = true), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        place(key("◀", l.left, 72, Ui.CARD, 22f, repeat = true), Gravity.START or Gravity.CENTER_VERTICAL)
        place(key("▶", l.right, 72, Ui.CARD, 22f, repeat = true), Gravity.END or Gravity.CENTER_VERTICAL)
        place(key("OK", l.ok, 96, Ui.KEY, 20f), Gravity.CENTER)
        body.addView(pad, LinearLayout.LayoutParams(padSize, padSize).apply { bottomMargin = dp(20) })

        for (r in l.rows) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            val size = if (r.size >= 4) 64 else 72
            for (k in r) {
                row.addView(key(k.label, k.signal, size, Ui.KEY, if (k.label.length > 3) 13f else 15f, repeat = k.repeat),
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        leftMargin = dp(8); rightMargin = dp(8); topMargin = dp(6); bottomMargin = dp(6)
                    })
            }
            body.addView(row)
        }
        setContentView(root)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun key(label: String, signal: IrSignal, sizeDp: Int, color: Int, textSize: Float,
                    repeat: Boolean = false, power: Boolean = false): View {
        val bg = Ui.rounded(color, 0f, oval = true)
        var repeater: Runnable? = null
        return TextView(this).apply {
            text = label
            this.textSize = textSize
            setTextColor(Ui.TEXT)
            gravity = Gravity.CENTER
            background = if (power) LayerDrawable(arrayOf(bg, Ui.PowerGlyph(dp(3).toFloat()))) else bg
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
            width = dp(sizeDp); height = dp(sizeDp)
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        bg.setColor(Ui.KEY_PRESSED)
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        blaster.send(signal)
                        if (repeat) {
                            val r = object : Runnable {
                                override fun run() { blaster.send(signal); handler.postDelayed(this, 180) }
                            }
                            repeater = r
                            handler.postDelayed(r, 450)
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        bg.setColor(color)
                        repeater?.let { handler.removeCallbacks(it) }
                        repeater = null
                    }
                }
                true
            }
        }
    }

    // Phone volume keys control the device volume too.
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val s = when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> volUp
            KeyEvent.KEYCODE_VOLUME_DOWN -> volDown
            else -> null
        } ?: return super.onKeyDown(keyCode, event)
        blaster.send(s)
        return true
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        if (::blaster.isInitialized) blaster.close()
    }
}
