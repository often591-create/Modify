package com.often591.modify.autodial

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Toast

/** Full-screen "switch back to the original phone app?" screen. */
class ReminderActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        Notif.cancelAlert(this)

        val root = Ui.vertical(this, 32).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(Color.rgb(176, 0, 32))
        }
        root.addView(Ui.text(this, "⚠️ 别忘了！", 34f, bold = true, color = Color.WHITE).apply { gravity = Gravity.CENTER })
        root.addView(Ui.text(
            this,
            "默认电话目前还是「自动重拨」。\n不改回去的话，来电也会由这个 App 处理。\n\n" +
                "按下面的按钮后，在「电话 / 拨号」里选回 vivo 原本的「电话」。",
            19f, color = Color.WHITE
        ).apply { gravity = Gravity.CENTER })
        root.addView(Ui.button(this, "切换回原厂电话") {
            DialerRole.openDefaultAppsSettings(this)
            Toast.makeText(this, "请在「电话 / 拨号」里选回原本的「电话」", Toast.LENGTH_LONG).show()
            finish()
        })
        root.addView(Ui.button(this, "继续使用自动重拨") { finish() })
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (!DialerRole.isDefault(this)) {
            stopService(Intent(this, ReminderService::class.java))
            Toast.makeText(this, "已恢复原厂电话 ✓", Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
