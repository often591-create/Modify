package com.often591.modify.autodial

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.telecom.TelecomManager
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var numberInput: EditText
    private lateinit var timeoutInput: EditText
    private lateinit var intervalInput: EditText
    private lateinit var maxInput: EditText
    private lateinit var defaultText: TextView
    private lateinit var statusText: TextView
    private lateinit var stopBtn: Button
    private lateinit var logText: TextView

    private val prefs by lazy { getSharedPreferences("autodial", MODE_PRIVATE) }
    private val listener: () -> Unit = { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        handleDialIntent(intent)
        // Nothing is asked on open: the phone permission and the default-phone role are requested when the user starts a call.
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDialIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        RedialController.addListener(listener)
        refresh()
        val svc = Intent(this, ReminderService::class.java)
        if (DialerRole.isDefault(this)) {
            try { startForegroundService(svc) } catch (_: Exception) { }
        } else {
            stopService(svc)
        }
    }

    override fun onPause() {
        super.onPause()
        RedialController.removeListener(listener)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (RedialController.running) {
            // Keep redialing in the background; only the "退出" button stops it.
            moveTaskToBack(true)
        } else {
            exitApp()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_ROLE) {
            refresh()
            if (!DialerRole.isDefault(this)) {
                Toast.makeText(this, "还没设成默认电话，点上方红字可以再设一次", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun handleDialIntent(i: Intent?) {
        val n = i?.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart
        if (!n.isNullOrBlank()) numberInput.setText(n)
    }

    private fun requestRuntimePermissions() {
        val perms = mutableListOf(Manifest.permission.CALL_PHONE)
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = perms.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), REQ_PERM)
    }

    @Suppress("DEPRECATION")
    private fun requestDefaultDialer() {
        val i = DialerRole.requestIntent(this)
        if (i != null) {
            try {
                startActivityForResult(i, REQ_ROLE)
                return
            } catch (_: Exception) {
            }
        }
        DialerRole.openDefaultAppsSettings(this)
    }

    private fun numberField(hint: String, value: String, type: Int) =
        EditText(this).apply {
            this.hint = hint
            setText(value)
            inputType = type
            textSize = 20f
        }

    private fun buildUi() {
        val root = Ui.vertical(this)
        root.addView(Ui.text(this, "自动重拨  v1.2", 28f, bold = true))

        defaultText = Ui.text(this, "", 16f).apply {
            setOnClickListener {
                if (DialerRole.isDefault(this@MainActivity)) DialerRole.openDefaultAppsSettings(this@MainActivity)
                else requestDefaultDialer()
            }
        }
        root.addView(defaultText)

        root.addView(Ui.text(this, "电话号码", bold = true))
        numberInput = numberField("输入要拨打的号码", prefs.getString("number", "") ?: "", InputType.TYPE_CLASS_PHONE)
        root.addView(numberInput)

        val num = InputType.TYPE_CLASS_NUMBER
        root.addView(Ui.text(this, "几秒没人接就挂断重拨（建议 15～25）"))
        timeoutInput = numberField("20", prefs.getInt("timeout", 20).toString(), num)
        root.addView(timeoutInput)
        root.addView(Ui.text(this, "每次重拨前等几秒"))
        intervalInput = numberField("自定义秒数", prefs.getInt("interval", 2).toString(), num)
        val presets = listOf(0, 2, 4, 6, 8, 10)
        val presetBtns = presets.map { v ->
            Ui.button(this, "$v") { intervalInput.setText(v.toString()) }.apply { minWidth = 0; minimumWidth = 0 }
        }
        root.addView(Ui.row(this, *presetBtns.toTypedArray()))
        root.addView(Ui.row(this, Ui.text(this, "自定义："), intervalInput))
        fun highlight() {
            val cur = intervalInput.text.toString().trim().toIntOrNull()
            presets.forEachIndexed { idx, v ->
                presetBtns[idx].setTextColor(if (v == cur) Color.rgb(0, 90, 200) else Color.BLACK)
                presetBtns[idx].setTypeface(null, if (v == cur) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            }
        }
        intervalInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) { highlight() }
        })
        highlight()

        root.addView(android.widget.CheckBox(this).apply {
            text = "通话默认开免提（通话中可切换听筒）"
            textSize = 16f
            isChecked = prefs.getBoolean("speaker", true)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("speaker", on).apply() }
        })
        root.addView(Ui.text(this, "最多拨几次"))
        maxInput = numberField("50", prefs.getInt("max", 50).toString(), num)
        root.addView(maxInput)

        root.addView(Ui.button(this, "▶ 开始自动重拨") { startRedial() })
        stopBtn = Ui.button(this, "■ 停止重拨") { RedialController.stop("已手动停止重拨") }
        root.addView(stopBtn)
        statusText = Ui.text(this, "", 18f, bold = true, color = Color.rgb(0, 90, 200))
        root.addView(statusText)
        root.addView(Ui.button(this, "普通拨打一次（不重拨）") { callOnce() })
        root.addView(Ui.button(this, "退出") { exitApp() })

        root.addView(Ui.text(this, "\n通话记录（出问题时截图给我）", 16f, bold = true))
        logText = Ui.text(this, "", 13f, color = Color.DKGRAY)
        root.addView(logText)

        root.addView(Ui.text(this, "\n第一次使用（vivo 必做）", 18f, bold = true))
        root.addView(Ui.text(
            this,
            "1. 打开「悬浮窗 / 显示在其他应用上层」权限，退出提醒才能全屏弹出。\n" +
                "2. 设置 → 电池 → 后台耗电管理 → 自动重拨 → 允许后台高耗电。\n" +
                "3. 设置 → 应用与权限 → 权限管理 → 自启动 → 打开自动重拨。\n" +
                "4. 在最近任务里把本 App 往下拉，锁定。",
            15f
        ))
        root.addView(Ui.button(this, "开启悬浮窗权限") {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } catch (_: Exception) {
                openAppSettings()
            }
        })
        root.addView(Ui.button(this, "打开本 App 的设置页") { openAppSettings() })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun openAppSettings() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
        }
    }

    private fun readNumber(): String? {
        val n = numberInput.text.toString().trim()
        if (n.isEmpty()) {
            Toast.makeText(this, "请先输入电话号码", Toast.LENGTH_SHORT).show()
            return null
        }
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "需要「拨打电话」权限", Toast.LENGTH_SHORT).show()
            requestRuntimePermissions()
            return null
        }
        return n
    }

    private fun intOf(e: EditText, def: Int, min: Int, max: Int): Int =
        (e.text.toString().trim().toIntOrNull() ?: def).coerceIn(min, max)

    private fun startRedial() {
        val n = readNumber() ?: return
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            requestRuntimePermissions()
            return
        }
        if (!DialerRole.isDefault(this)) {
            Toast.makeText(this, "要先设成默认电话，才能判断对方有没有接", Toast.LENGTH_LONG).show()
            requestDefaultDialer()
            return
        }
        val t = intOf(timeoutInput, 20, 5, 120)
        val i = intOf(intervalInput, 2, 0, 60)
        val m = intOf(maxInput, 50, 1, 999)
        prefs.edit().putString("number", n).putInt("timeout", t).putInt("interval", i).putInt("max", m).apply()
        RedialController.start(this, n, t, i, m)
    }

    private fun callOnce() {
        val n = readNumber() ?: return
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            requestRuntimePermissions()
            return
        }
        try {
            getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", n, null), Bundle())
        } catch (_: SecurityException) {
            Toast.makeText(this, "没有拨打电话的权限", Toast.LENGTH_SHORT).show()
        }
    }

    private fun exitApp() {
        RedialController.stop("已退出")
        if (DialerRole.isDefault(this)) {
            startActivity(Intent(this, ReminderActivity::class.java))
        }
        finish()
    }

    private fun refresh() {
        if (DialerRole.isDefault(this)) {
            defaultText.text = "✅ 已是默认电话，可以自动判断接通"
            defaultText.setTextColor(Color.rgb(0, 130, 60))
        } else {
            defaultText.text = "❌ 还不是默认电话（点这里设置）"
            defaultText.setTextColor(Color.rgb(200, 0, 0))
        }
        statusText.text = RedialController.status
        stopBtn.isEnabled = RedialController.running
        logText.text = RedialController.log.joinToString("\n")
    }

    companion object {
        private const val REQ_ROLE = 1
        private const val REQ_PERM = 2
    }
}
