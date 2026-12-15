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
        root.addView(Ui.text(this, "⚠️ 別忘了！", 34f, bold = true, color = Color.WHITE).apply { gravity = Gravity.CENTER })
        root.addView(Ui.text(
            this,
            "預設電話目前還是「自動重撥」。\n不改回去的話，來電也會由這個 App 處理。\n\n" +
                "按下面的按鈕後，在「電話 / 撥號」裡選回 vivo 原本的「電話」。",
            19f, color = Color.WHITE
        ).apply { gravity = Gravity.CENTER })
        root.addView(Ui.button(this, "切換回原廠電話") {
            DialerRole.openDefaultAppsSettings(this)
            Toast.makeText(this, "請在「電話 / 撥號」裡選回原本的「電話」", Toast.LENGTH_LONG).show()
            finish()
        })
        root.addView(Ui.button(this, "繼續使用自動重撥") { finish() })
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (!DialerRole.isDefault(this)) {
            stopService(Intent(this, ReminderService::class.java))
            Toast.makeText(this, "已恢復原廠電話 ✓", Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
