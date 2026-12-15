package com.often591.modify.autodial

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.os.VibrationEffect
import android.os.Vibrator
import android.telecom.Call
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager

/**
 * The redial loop:
 * dial -> start timer once the call is actually dialing ->
 *   answered (STATE_ACTIVE)            => stop redialing, keep the call
 *   timeout without answer             => hang up
 *   call ended without being answered  => wait [intervalSec], dial again
 */
@Suppress("DEPRECATION")
object RedialController {
    private val handler = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<() -> Unit>()
    private var appContext: Context? = null

    var number: String? = null; private set
    var running = false; private set
    var attempt = 0; private set
    var status = ""; private set
    var lastCall: Call? = null; private set
    private var phoneAccount: PhoneAccountHandle? = null

    private var timeoutSec = 20
    private var intervalSec = 3
    private var maxAttempts = 50
    private var awaitingCall = false
    private var timerStarted = false
    private var deadline = 0L

    /** Recent events, shown on screen to help diagnose problems. */
    val log = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private fun addLog(s: String) {
        log.addFirst("${fmt.format(Date())}  $s")
        while (log.size > 20) log.removeLast()
    }

    fun stateName(state: Int): String = when (state) {
        Call.STATE_NEW -> "NEW"
        Call.STATE_CONNECTING -> "CONNECTING(连接中)"
        Call.STATE_DIALING -> "DIALING(拨号/响铃中)"
        Call.STATE_RINGING -> "RINGING(来电)"
        Call.STATE_ACTIVE -> "ACTIVE(已接通)"
        Call.STATE_HOLDING -> "HOLDING"
        Call.STATE_DISCONNECTING -> "DISCONNECTING"
        Call.STATE_DISCONNECTED -> "DISCONNECTED(已结束)"
        Call.STATE_SELECT_PHONE_ACCOUNT -> "SELECT_SIM"
        else -> "状态$state"
    }

    /** Seconds left before this attempt is hung up, or null if no countdown is running. */
    fun secondsLeft(): Int? {
        if (!running || !timerStarted || lastCall == null) return null
        val ms = deadline - SystemClock.elapsedRealtime()
        return if (ms > 0) ((ms + 999) / 1000).toInt() else 0
    }

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    private fun changed() { listeners.toList().forEach { it() } }

    fun start(ctx: Context, number: String, timeout: Int, interval: Int, max: Int) {
        stopInternal()
        appContext = ctx.applicationContext
        this.number = number
        timeoutSec = timeout
        intervalSec = interval
        maxAttempts = max
        attempt = 0
        log.clear()
        phoneAccount = null
        lastCall = null
        running = true
        dialNext()
    }

    fun stop(reason: String) {
        val wasRunning = running
        stopInternal()
        if (wasRunning) {
            status = reason
            changed()
        }
    }

    private fun stopInternal() {
        running = false
        awaitingCall = false
        handler.removeCallbacks(timeoutRunnable)
        handler.removeCallbacks(nextRunnable)
        handler.removeCallbacks(watchdog)
    }

    private val nextRunnable = Runnable { dialNext() }

    private val timeoutRunnable = Runnable {
        val c = lastCall
        if (c != null) addLog("计时到（${timeoutSec}秒），当时状态=${stateName(c.state)}")
        if (running && c != null && c.state != Call.STATE_ACTIVE && c.state != Call.STATE_DISCONNECTED) {
            status = "${timeoutSec} 秒没人接，挂断后重拨"
            changed()
            c.disconnect()
        }
    }

    // If the system never reports the call (e.g. no signal), try again.
    private val watchdog = Runnable {
        if (running && awaitingCall) {
            awaitingCall = false
            status = "第 $attempt 次没拨出去，$intervalSec 秒后重试"
            changed()
            handler.postDelayed(nextRunnable, maxOf(intervalSec * 1000L, 500L))
        }
    }

    private fun dialNext() {
        if (!running) return
        if (attempt >= maxAttempts) {
            stop("已经拨了 $attempt 次都没人接，自动停止")
            return
        }
        val ctx = appContext ?: return
        attempt++
        awaitingCall = true
        timerStarted = false
        lastCall = null
        status = "第 $attempt 次拨号中…"
        addLog("第 $attempt 次拨号")
        changed()
        val extras = Bundle()
        phoneAccount?.let { extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, it) }
        try {
            ctx.getSystemService(TelecomManager::class.java)
                .placeCall(Uri.fromParts("tel", number, null), extras)
        } catch (e: SecurityException) {
            stop("没有拨打电话的权限")
            return
        }
        handler.postDelayed(watchdog, 15000)
    }

    fun onCallAdded(call: Call) {
        if (!running || !awaitingCall) return
        if (android.os.Build.VERSION.SDK_INT >= 29 && call.details.callDirection != Call.Details.DIRECTION_OUTGOING) return
        awaitingCall = false
        handler.removeCallbacks(watchdog)
        lastCall = call
        addLog("系统回报通话建立，状态=${stateName(call.state)}")
        if (call.state == Call.STATE_DIALING || call.state == Call.STATE_CONNECTING) startTimer()
    }

    /** Remember the SIM the user picked so later attempts don't ask again. */
    fun onAccountSelected(call: Call, handle: PhoneAccountHandle) {
        if (running && call === lastCall) phoneAccount = handle
    }

    private fun startTimer() {
        if (timerStarted) return
        timerStarted = true
        deadline = SystemClock.elapsedRealtime() + timeoutSec * 1000L
        addLog("开始计时 ${timeoutSec} 秒")
        handler.postDelayed(timeoutRunnable, timeoutSec * 1000L)
    }

    fun onCallStateChanged(call: Call, state: Int) {
        if (call !== lastCall) return
        addLog("状态→${stateName(state)}")
        when (state) {
            Call.STATE_DIALING, Call.STATE_CONNECTING -> if (running) startTimer()
            Call.STATE_ACTIVE -> if (running) {
                stopInternal()
                status = "✅ 已接通！（第 $attempt 次）"
                vibrate()
                changed()
            }
            Call.STATE_DISCONNECTED -> {
                handler.removeCallbacks(timeoutRunnable)
                if (running) {
                    status = "第 $attempt 次没接通，$intervalSec 秒后重拨"
                    changed()
                    handler.postDelayed(nextRunnable, maxOf(intervalSec * 1000L, 500L))
                }
            }
        }
    }

    private fun vibrate() {
        try {
            val v = appContext?.getSystemService(Vibrator::class.java) ?: return
            v.vibrate(VibrationEffect.createOneShot(600, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {
        }
    }
}
