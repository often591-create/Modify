package com.often591.modify.tv

import android.app.Activity
import android.view.MotionEvent
import android.view.View
import com.often591.modify.Motion
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.often591.modify.R

internal fun Activity.remoteBody(root: LinearLayout,body: LinearLayout) {
    val scroll=ScrollView(this).apply { isFillViewport=true; addView(body) }
    root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
}

/** A scroll must not trigger a key. Short taps and accessibility actions share performClick. */
internal class RemotePress {
    private val releases=mutableListOf<()->Unit>()
    fun clear() { releases.forEach { it() } }
    // TextView already implements performClick. Touch taps explicitly invoke the same listener as TalkBack.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    fun bind(view: TextView, power: Boolean, paint:(Boolean)->Unit, down:()->Unit, up:()->Unit) {
        var pending=false
        var held=false
        fun feedback(on:Boolean) {
            paint(on)
            view.isPressed=on
        }
        val start=Runnable {
            if(pending && view.hasWindowFocus()) { held=true;down() }
        }
        fun release(){
            view.removeCallbacks(start)
            if(held)up()
            if(pending)feedback(false)
            pending=false;held=false
        }
        releases.add(::release)
        Motion.press(view)
        view.isFocusable=true
        view.contentDescription=if(power)view.context.getString(R.string.remote_power_key) else view.text
        view.setOnClickListener { down();up() }
        view.setOnTouchListener { v,event ->
            when(event.actionMasked){
                MotionEvent.ACTION_DOWN -> {
                    release();pending=true;feedback(true)
                    Motion.tap(v)
                    if(!power)v.postDelayed(start,150)
                }
                MotionEvent.ACTION_MOVE -> if(event.x<0||event.y<0||event.x>=v.width||event.y>=v.height)release()
                MotionEvent.ACTION_UP -> {
                    val click=pending&&!held
                    release()
                    if(click)v.performClick()
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> release()
            }
            true
        }
    }
}
