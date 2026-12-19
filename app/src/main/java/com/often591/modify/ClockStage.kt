package com.often591.modify

import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.view.*
import android.widget.*

/** The wallpaper is edge-to-edge. Only the digits and tap targets use safe insets. */
internal class ClockStage(private val host: Activity) : FrameLayout(host) {
    val backgroundLayer = FrameLayout(host)
    private val content = FrameLayout(host)
    private val controls = mutableListOf<View>()
    private val fade = Runnable { controls.forEach { it.animate().alpha(.31f).setDuration(350).start() } }

    init {
        setBackgroundColor(Color.BLACK)
        addView(backgroundLayer)
        addView(content)
        val window = host.window
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        if (Build.VERSION.SDK_INT >= 28) {
            val attrs = window.attributes
            attrs.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30)
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = attrs
        }
        setOnApplyWindowInsetsListener { _, insets ->
            val radius = if (Build.VERSION.SDK_INT >= 31)
                (0..3).maxOf { insets.getRoundedCorner(it)?.radius ?: 0 } else 0
            // A point 30% of a radius in from both edges is inside a circular corner.
            val corner = maxOf(dp(4), kotlin.math.ceil(radius * .30).toInt())
            if (Build.VERSION.SDK_INT >= 28) {
                val cut = insets.displayCutout
                content.setPadding(maxOf(corner, cut?.safeInsetLeft ?: 0),
                    maxOf(corner, cut?.safeInsetTop ?: 0), maxOf(corner, cut?.safeInsetRight ?: 0),
                    maxOf(corner, cut?.safeInsetBottom ?: 0))
            } else content.setPadding(corner,corner,corner,corner)
            insets
        }
    }

    private fun dp(n: Int) = Ui.dp(host, n)

    fun immersive() {
        if (Build.VERSION.SDK_INT >= 30) {
            host.window.insetsController?.apply {
                systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsets.Type.systemBars())
            }
        } else {
            host.window.decorView.systemUiVisibility = SYSTEM_UI_FLAG_LAYOUT_STABLE or
                SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                SYSTEM_UI_FLAG_HIDE_NAVIGATION or SYSTEM_UI_FLAG_FULLSCREEN or SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    fun face(time: TextView, date: TextView, world: TextView): LinearLayout {
        val box = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(5),dp(12),dp(5),dp(30))
            addOnLayoutChangeListener { _,left,_,right,_,_,_,_,_ ->
                val gap = maxOf(dp(46), (right-left)/7)
                for (line in arrayOf(date, world)) {
                    if (line.paddingLeft != gap) line.setPadding(gap,0,gap,0)
                }
            }
        }
        time.tag = "clock.time"
        date.tag = "clock.date"
        for (v in listOf(time, date, world)) {
            v.gravity = Gravity.CENTER
            v.includeFontPadding = false
            v.maxLines = 1
            v.textDirection = TEXT_DIRECTION_LOCALE
            val maxSize = if (v === time) 2048 else dp(44)
            v.setAutoSizeTextTypeUniformWithConfiguration(6, maxSize, 1, android.util.TypedValue.COMPLEX_UNIT_PX)
        }
        time.textDirection = TEXT_DIRECTION_LTR
        time.fontFeatureSettings = "tnum"
        // Keep the date directly below the digits on tall tablets as well as wide phones.
        box.addView(time, LinearLayout.LayoutParams(-1, 0, 4f))
        box.addView(date, LinearLayout.LayoutParams(-1, 0, 1f))
        box.addView(world, LinearLayout.LayoutParams(-1, 0, .75f))
        content.addView(box)
        return box
    }

    fun corner(icon: Int, title: Int, id: String, gravity: Int): ImageButton {
        val button = ImageButton(host).apply {
            alpha = .31f
            setImageResource(icon)
            setColorFilter(Color.WHITE)
            contentDescription = host.getString(title)
            tag = id
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(14),dp(14),dp(14),dp(14))
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x50ffffff),
                android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(0x66000000)
                },null)
        }
        controls.add(button)
        content.addView(button, LayoutParams(dp(48),dp(48),gravity))
        return button
    }

    private var touched = false

    fun rest() {
        if (!touched) return
        touched = false
        removeCallbacks(fade)
        controls.forEach {
            it.animate().cancel()
            it.alpha = .31f
        }
    }

    fun reveal() {
        touched = true
        removeCallbacks(fade)
        controls.forEach { it.animate().alpha(1f).setDuration(130).start() }
        postDelayed(fade, 2800)
    }
    override fun onDetachedFromWindow() {
        removeCallbacks(fade)
        super.onDetachedFromWindow()
    }
}
