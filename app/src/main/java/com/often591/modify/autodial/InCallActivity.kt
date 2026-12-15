package com.often591.modify.autodial

import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

@Suppress("DEPRECATION")
class InCallActivity : Activity() {

    private lateinit var numberText: TextView
    private lateinit var stateText: TextView
    private lateinit var redialText: TextView
    private lateinit var answerBtn: Button
    private lateinit var hangupBtn: Button
    private lateinit var speakerBtn: Button
    private lateinit var muteBtn: Button
    private lateinit var stopRedialBtn: Button
    private lateinit var simBox: LinearLayout

    private val listener: () -> Unit = { refresh() }
    private val ticker = android.os.Handler(android.os.Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { refresh(); ticker.postDelayed(this, 500) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val root = Ui.vertical(this, 24).apply { gravity = Gravity.CENTER_HORIZONTAL }
        numberText = Ui.text(this, "", 30f, bold = true).apply { gravity = Gravity.CENTER }
        stateText = Ui.text(this, "", 20f).apply { gravity = Gravity.CENTER }
        redialText = Ui.text(this, "", 18f, color = Color.rgb(0, 90, 200)).apply { gravity = Gravity.CENTER }
        simBox = Ui.vertical(this, 0)

        answerBtn = Ui.button(this, "接听") { CallRegistry.primary?.answer(VideoProfile.STATE_AUDIO_ONLY) }
        hangupBtn = Ui.button(this, "挂断") {
            val c = CallRegistry.primary ?: return@button
            if (c.state == Call.STATE_RINGING) c.reject(false, null) else c.disconnect()
        }
        speakerBtn = Ui.button(this, "免提") { toggleSpeaker() }
        muteBtn = Ui.button(this, "静音") {
            val s = CallRegistry.service ?: return@button
            s.setMuted(!(s.callAudioState?.isMuted ?: false))
        }
        stopRedialBtn = Ui.button(this, "停止自动重拨") { RedialController.stop("已手动停止重拨") }

        root.addView(numberText)
        root.addView(stateText)
        root.addView(redialText)
        root.addView(simBox)
        root.addView(Ui.row(this, answerBtn, hangupBtn))
        root.addView(Ui.row(this, speakerBtn, muteBtn))
        root.addView(stopRedialBtn)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        CallRegistry.addListener(listener)
        RedialController.addListener(listener)
        refresh()
        ticker.post(tick)
    }

    override fun onPause() {
        super.onPause()
        CallRegistry.removeListener(listener)
        RedialController.removeListener(listener)
        ticker.removeCallbacks(tick)
    }

    private fun toggleSpeaker() {
        val s = CallRegistry.service ?: return
        CallRegistry.primary?.let { CallRegistry.manualRoute.add(it) }
        val onSpeaker = s.callAudioState?.route == CallAudioState.ROUTE_SPEAKER
        s.setAudioRoute(if (onSpeaker) CallAudioState.ROUTE_WIRED_OR_EARPIECE else CallAudioState.ROUTE_SPEAKER)
    }

    private fun stateLabel(state: Int): String = when (state) {
        Call.STATE_NEW, Call.STATE_CONNECTING -> "连接中…"
        Call.STATE_DIALING -> "拨号中（对方响铃）…"
        Call.STATE_RINGING -> "来电"
        Call.STATE_ACTIVE -> "通话中"
        Call.STATE_HOLDING -> "保持中"
        Call.STATE_DISCONNECTING -> "挂断中…"
        Call.STATE_DISCONNECTED -> "已结束"
        Call.STATE_SELECT_PHONE_ACCOUNT -> "请选择用哪张 SIM 卡"
        else -> ""
    }

    private fun refresh() {
        val call = CallRegistry.primary
        val live = call != null && call.state != Call.STATE_DISCONNECTED
        if (!live && !RedialController.running) {
            finish()
            return
        }
        numberText.text = call?.details?.handle?.schemeSpecificPart ?: RedialController.number ?: ""
        stateText.text = if (live) stateLabel(call!!.state) else "等待重拨…"

        val showRedial = RedialController.running || (call != null && call === RedialController.lastCall)
        val left = RedialController.secondsLeft()
        redialText.text = if (!showRedial) "" else
            RedialController.status + (if (left != null) "\n还剩 $left 秒没接就挂断" else "")

        answerBtn.visibility = if (live && call!!.state == Call.STATE_RINGING) View.VISIBLE else View.GONE
        hangupBtn.isEnabled = live
        stopRedialBtn.visibility = if (RedialController.running) View.VISIBLE else View.GONE

        val audio = CallRegistry.service?.callAudioState
        speakerBtn.text = if (audio?.route == CallAudioState.ROUTE_SPEAKER) "🔊 免提中 → 切换听筒" else "📞 听筒中 → 切换免提"
        muteBtn.text = if (audio?.isMuted == true) "取消静音" else "静音"

        buildSimButtons(if (live && call!!.state == Call.STATE_SELECT_PHONE_ACCOUNT) call else null)
    }

    private fun buildSimButtons(call: Call?) {
        simBox.removeAllViews()
        if (call == null) return
        val accounts: List<PhoneAccountHandle> =
            if (Build.VERSION.SDK_INT >= 33) {
                call.details.intentExtras?.getParcelableArrayList(Call.AVAILABLE_PHONE_ACCOUNTS, PhoneAccountHandle::class.java)
            } else {
                call.details.intentExtras?.getParcelableArrayList<PhoneAccountHandle>(Call.AVAILABLE_PHONE_ACCOUNTS)
            } ?: emptyList()
        val tm = getSystemService(TelecomManager::class.java)
        accounts.forEachIndexed { i, h ->
            val label = try { tm.getPhoneAccount(h)?.label?.toString() } catch (_: Exception) { null }
            simBox.addView(Ui.button(this, "用 ${label ?: "SIM ${i + 1}"} 拨打") {
                RedialController.onAccountSelected(call, h)
                call.phoneAccountSelected(h, false)
            })
        }
    }
}
