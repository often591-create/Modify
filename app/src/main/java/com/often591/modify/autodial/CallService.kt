package com.often591.modify.autodial

import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService

/** The system hands every call to this service while the app is the default phone app. */
@Suppress("DEPRECATION")
class CallService : InCallService() {

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            applyDefaultSpeaker(call, state)
            RedialController.onCallStateChanged(call, state)
            updateNotification()
            CallRegistry.notifyChanged()
        }
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        CallRegistry.service = this
        CallRegistry.calls.add(call)
        call.registerCallback(callback)
        RedialController.onCallAdded(call)
        applyDefaultSpeaker(call, call.state)
        updateNotification()
        try {
            startActivity(Intent(this, InCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            // The notification (full-screen for incoming calls) still lets the user open the call screen.
        }
        CallRegistry.notifyChanged()
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        call.unregisterCallback(callback)
        CallRegistry.calls.remove(call)
        CallRegistry.manualRoute.remove(call)
        updateNotification()
        CallRegistry.notifyChanged()
    }

    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        CallRegistry.notifyChanged()
    }

    override fun onDestroy() {
        if (CallRegistry.service === this) CallRegistry.service = null
        super.onDestroy()
    }

    /** Turn on speaker when an outgoing call starts dialing and again when it connects
     *  (some phones reset the route on connect), unless the user switched it by hand. */
    private fun applyDefaultSpeaker(call: Call, state: Int) {
        if (state != Call.STATE_DIALING && state != Call.STATE_ACTIVE) return
        if (call in CallRegistry.manualRoute) return
        if (!getSharedPreferences("autodial", MODE_PRIVATE).getBoolean("speaker", true)) return
        setAudioRoute(CallAudioState.ROUTE_SPEAKER)
    }

    private fun updateNotification() {
        val c = CallRegistry.primary
        if (c == null || c.state == Call.STATE_DISCONNECTED) {
            Notif.cancelCall(this)
        } else {
            val number = c.details.handle?.schemeSpecificPart ?: "未知号码"
            Notif.showCall(this, number, c.state == Call.STATE_RINGING)
        }
    }
}
