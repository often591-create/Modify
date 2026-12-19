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
    private val controls = mutableListOf<ImageButton>()
    private val fade = Runnable { controls.forEach { it.animate().alpha(.31f).setDuration(350).start() } }

    init {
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
            val hidden = host.window.decorView.rootWindowInsets?.let {
                !it.isVisible(WindowInsets.Type.statusBars()) && !it.isVisible(WindowInsets.Type.navigationBars())
            } == true
            host.window.insetsController?.apply {
                systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (!hidden) hide(WindowInsets.Type.systemBars())
            }
        } else {
            host.window.decorView.systemUiVisibility = SYSTEM_UI_FLAG_LAYOUT_STABLE or
                SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                SYSTEM_UI_FLAG_HIDE_NAVIGATION or SYSTEM_UI_FLAG_FULLSCREEN or SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    fun face(time: TextView, date: TextView, world: TextView): LinearLayout {
        val box = object : LinearLayout(host) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                // Set the safe width before measuring, without a second layout after rotation.
                val w = MeasureSpec.getSize(widthMeasureSpec)
                val h = MeasureSpec.getSize(heightMeasureSpec)
                // In portrait keep the three rows together in the centre of the full tap area.
                val faceHeight = if (world.visibility == VISIBLE) w * 3 / 5 else w / 2
                val inset = ((h - maxOf(dp(165),faceHeight)) / 2).coerceAtLeast(0)
                if (paddingTop != dp(12) + inset)
                    setPadding(dp(5),dp(12)+inset,dp(5),dp(30)+inset)
                val gap = maxOf(dp(46), w/7)
                if (date.paddingLeft != gap) {
                    date.setPadding(gap,0,gap,0)
                    world.setPadding(gap,0,gap,0)
                }
                super.onMeasure(widthMeasureSpec,heightMeasureSpec)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(5),dp(12),dp(5),dp(30))
        }
        time.tag = "clock.time"
        date.tag = "clock.date"
        world.tag = "clock.zone"
        for (v in listOf(time, date, world)) {
            v.gravity = Gravity.CENTER
            v.includeFontPadding = false
            v.maxLines = 1
            v.textDirection = TEXT_DIRECTION_LOCALE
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
        val button = ImageButton(host,null,0).apply {
            isFocusable = true
            // Blend glyph and backing independently. The dark disc can show through
            // translucent pixels without compositing a separate offscreen layer.
            forceHasOverlappingRendering(false)
            alpha = .31f
            setImageResource(icon)
            setColorFilter(Color.WHITE)
            contentDescription = host.getString(title)
            tooltipText = contentDescription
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

    fun tintCorners(bright: (View) -> Boolean) {
        for (button in controls) {
            val light = bright(button)
            val backing = (button.background as android.graphics.drawable.RippleDrawable)
                .getDrawable(0) as android.graphics.drawable.GradientDrawable
            val color = if (light) 0xff101418.toInt() else Color.WHITE
            if (button.imageTintList?.defaultColor != color) {
                button.clearColorFilter()
                button.imageTintList = android.content.res.ColorStateList.valueOf(color)
                backing.setColor(if (light) 0x99ffffff.toInt() else 0x66000000)
            }
        }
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

/** The single line uses its actual glyph advances instead of laying out candidate sizes. */
internal class ClockDigits @JvmOverloads constructor(context: android.content.Context, private val cap: Int = 2048) : TextView(context) {
    private val probe = android.text.TextPaint()
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
        val h = MeasureSpec.getSize(heightMeasureSpec) - compoundPaddingTop - compoundPaddingBottom
        if (w > 2 && h > 2 && text.isNotEmpty()) {
            probe.set(paint)
            probe.textSize = 256f
            val advance = probe.measureText(text,0,text.length).coerceAtLeast(1f)
            val line = (probe.descent()-probe.ascent()).coerceAtLeast(1f)
            var size = (256f * minOf((w-2)/advance,(h-2)/line)).toInt().coerceIn(6,cap.coerceAtLeast(6))
            // Hinted fonts can round each glyph independently at the final size.
            probe.textSize = size.toFloat()
            val actual = probe.measureText(text,0,text.length)
            if (actual > w-1) size = ((w-2)*size/actual).toInt().coerceAtLeast(6)
            if (textSize != size.toFloat()) setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,size.toFloat())
        }
        super.onMeasure(widthMeasureSpec,heightMeasureSpec)
    }
}
