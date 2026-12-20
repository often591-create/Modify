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
    private lateinit var quick: LinearLayout
    private val fade = Runnable {
        controls.forEach { it.animate().alpha(.31f).setDuration(350).start() }
        quick.animate().alpha(0f).setDuration(200).withEndAction { quick.visibility = GONE }.start()
    }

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
                // Keep time and date together. Leave the corners free for the touch targets.
                val side = if(w>h) minOf(dp(48),w/17) else maxOf(dp(5),w/28)
                val rows = (if(date.visibility==VISIBLE) 1 else 0) + (if(world.visibility==VISIBLE) 1 else 0)
                val height = minOf(h, (w * (34 + 7*rows))/100)
                val vertical = (h-height)/2
                if(paddingTop!=vertical || paddingLeft!=side)
                    setPadding(side,vertical,side,vertical)
                val start = if(vertical<dp(48)) maxOf(w/60,dp(48)-side) else w/60
                val end = maxOf(start,w/8)
                if(date.paddingLeft!=start || date.paddingRight!=end){
                    date.setPadding(start,0,end,0)
                    world.setPadding(start,0,end,0)
                }
                super.onMeasure(widthMeasureSpec,heightMeasureSpec)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER

        }
        time.tag = "clock.time"
        date.tag = "clock.date"
        world.tag = "clock.zone"
        for (v in listOf(time, date, world)) {
            v.gravity = if(v === time) Gravity.CENTER else Gravity.LEFT or Gravity.CENTER_VERTICAL
            v.includeFontPadding = false
            v.maxLines = 1
            v.textDirection = TEXT_DIRECTION_LOCALE
        }
        time.textDirection = TEXT_DIRECTION_LTR
        time.fontFeatureSettings = "tnum"
        time.textScaleX = .88f
        // Keep the date directly below the digits on tall tablets as well as wide phones.
        box.addView(time, LinearLayout.LayoutParams(-1, 0, 4.85f))
        box.addView(date, LinearLayout.LayoutParams(-1, 0, 1f))
        box.addView(world, LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(box)
        return box
    }

    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) {
        super.onSizeChanged(w,h,oldw,oldh)
        if (::quick.isInitialized) positionShortcuts(w,h)
    }

    private fun positionShortcuts(w: Int,h: Int) {
        val rail = w>h && h>=dp(256)
        quick.orientation = if(rail) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        for(i in 0 until quick.childCount) {
            quick.getChildAt(i).layoutParams = LinearLayout.LayoutParams(dp(if(rail)48 else 58),dp(48))
        }
        quick.layoutParams = LayoutParams(-2,-2,if(rail) Gravity.RIGHT or Gravity.CENTER_VERTICAL
            else Gravity.CENTER_HORIZONTAL or Gravity.TOP)
    }

    fun shortcuts(box: View, onTheme: Runnable, onDate: Runnable, onFormat: Runnable) {
        box.setOnClickListener {
            if (!::quick.isInitialized) buildShortcuts(onTheme,onDate,onFormat)
            reveal()
        }
    }

    private fun buildShortcuts(onTheme: Runnable, onDate: Runnable, onFormat: Runnable) {
        quick = LinearLayout(host)
        quick.visibility = GONE
        quick.gravity = Gravity.CENTER
        quick.background = Ui.round(0xe6222529.toInt(),16,host)
        val flags = resources.getStringArray(R.array.clock_opts)
        fun add(id: String, text: String, hint: String, action: Runnable) {
            val button = Button(host,null,0).apply {
                tag = id
                setText(text)
                textSize = 14f
                isAllCaps = false
                setPadding(0,0,0,0)
                setAutoSizeTextTypeUniformWithConfiguration(9,14,1,android.util.TypedValue.COMPLEX_UNIT_SP)
                maxLines = 1
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                contentDescription = hint
                tooltipText = hint
                isFocusable = true
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x45ffffff),null,Ui.round(Color.WHITE,14,host))
                setOnClickListener { action.run(); reveal() }
            }
            quick.addView(button)
        }
        add("clock.theme","◐",host.getString(R.string.clock_quick_light),onTheme)
        add("clock.calendar",flags[2],flags[2],onDate)
        add("clock.format","12/24",flags[0],onFormat)
        positionShortcuts(width,height)
        content.addView(quick)
    }

    fun plain(light: Boolean) {
        // The zoom transition replaces the window backdrop. Paint its content root once.
        host.findViewById<View>(android.R.id.content).setBackgroundColor(if (light) 0xfff5f5f5.toInt() else Color.BLACK)
        tintCorners { light }
    }

    fun corner(icon: Int, title: Int, id: String, gravity: Int): ImageButton {
        val button = ImageButton(host,null,0).apply {
            isFocusable = true
            // Blend glyph and backing independently. The dark disc can show through
            // translucent pixels without compositing a separate offscreen layer.
            forceHasOverlappingRendering(false)
            alpha = .31f
            setImageResource(icon)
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
                button.imageTintList = android.content.res.ColorStateList.valueOf(color)
                backing.setColor(if (light) 0x99ffffff.toInt() else 0x66000000)
            }
        }
    }

    private var touched = false

    fun rest() {
        if (!touched) return
        touched = false
        quick.animate().cancel()
        quick.visibility = GONE
        removeCallbacks(fade)
        controls.forEach {
            it.animate().cancel()
            it.alpha = .31f
        }
    }

    private fun reveal() {
        touched = true
        quick.animate().cancel()
        if(quick.visibility!=VISIBLE)quick.alpha=0f
        quick.visibility=VISIBLE
        quick.animate().alpha(1f).setDuration(130).start()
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
    private var fittedWidth=0
    private var fittedHeight=0
    private var fittedText:CharSequence?=null
    private var fittedFace:android.graphics.Typeface?=null
    private var fittedScale=0f
    private var fittedSize=0f
    private var fittedSpacing=0f
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
        val h = MeasureSpec.getSize(heightMeasureSpec) - compoundPaddingTop - compoundPaddingBottom
        // LinearLayout may measure a weighted child repeatedly. Reuse only an identical immutable run.
        val same = text is String && fittedText==text && fittedWidth==w && fittedHeight==h &&
            fittedFace===typeface && fittedScale==textScaleX && fittedSize==textSize && fittedSpacing==letterSpacing
        if (!same && w > 2 && h > 2 && text.isNotEmpty()) {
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
        if (!same) {
            fittedText=text
            fittedWidth=w
            fittedHeight=h
            fittedFace=typeface
            fittedScale=textScaleX
            fittedSize=textSize
            fittedSpacing=letterSpacing
        }
        super.onMeasure(widthMeasureSpec,heightMeasureSpec)
    }
}
