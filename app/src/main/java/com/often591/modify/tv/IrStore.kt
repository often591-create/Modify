package com.often591.modify.tv

import android.content.Context
import android.hardware.ConsumerIrManager
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.often591.modify.tv.core.HitachiAc
import com.often591.modify.tv.core.IrCodes
import com.often591.modify.tv.core.IrSignal
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.Executors

enum class IrKind(val label: String) { SONY_TV("Sony 電視"), ONKYO_AMP("安橋擴大機"), HITACHI_AC("日立冷氣") }

data class IrDevice(
    val id: String,
    val kind: IrKind,
    var name: String,
    var variant: HitachiAc.Variant? = null,
    var power: Boolean = false,
    var mode: HitachiAc.Mode = HitachiAc.Mode.COOL,
    var temp: Int = 26,
    var fan: HitachiAc.Fan = HitachiAc.Fan.AUTO,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("kind", kind.name).put("name", name)
        .put("variant", variant?.name ?: JSONObject.NULL)
        .put("power", power).put("mode", mode.name).put("temp", temp).put("fan", fan.name)

    companion object {
        fun fromJson(o: JSONObject) = IrDevice(
            o.getString("id"), IrKind.valueOf(o.getString("kind")), o.getString("name"),
            if (o.isNull("variant")) null else HitachiAc.Variant.valueOf(o.getString("variant")),
            o.optBoolean("power"), HitachiAc.Mode.valueOf(o.optString("mode", "COOL")),
            o.optInt("temp", 26), HitachiAc.Fan.valueOf(o.optString("fan", "AUTO")),
        )

        fun new(kind: IrKind, variant: HitachiAc.Variant? = null) =
            IrDevice(UUID.randomUUID().toString(), kind, kind.label, variant)
    }
}

object IrStore {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ir_devices", Context.MODE_PRIVATE)

    internal fun prepare(ctx: Context) { prefs(ctx) }

    fun all(ctx: Context): MutableList<IrDevice> {
        val raw = prefs(ctx).getString("list", null) ?: return mutableListOf()
        val arr = JSONArray(raw)
        return MutableList(arr.length()) { IrDevice.fromJson(arr.getJSONObject(it)) }
    }

    fun get(ctx: Context, id: String) = all(ctx).firstOrNull { it.id == id }

    fun save(ctx: Context, d: IrDevice) {
        val list = all(ctx)
        val i = list.indexOfFirst { it.id == d.id }
        if (i >= 0) list[i] = d else list.add(d)
        prefs(ctx).edit().putString("list", JSONArray(list.map { it.toJson() }).toString()).apply()
    }

    fun delete(ctx: Context, id: String) {
        val list = all(ctx).filterNot { it.id == id }
        prefs(ctx).edit().putString("list", JSONArray(list.map { it.toJson() }).toString()).apply()
    }
}

/** Sends IR signals through the phone's built-in IR blaster, one at a time. */
class IrBlaster(ctx: Context) {
    private val app = ctx.applicationContext
    private val ir = app.getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager
    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    val available: Boolean get() = try { ir?.hasIrEmitter() == true } catch (_: Exception) { false }

    fun send(signal: IrSignal) {
        exec.execute {
            try {
                ir!!.transmit(signal.frequency, signal.pattern)
            } catch (e: Exception) {
                main.post { Toast.makeText(app, "紅外傳送失敗：${e.message ?: e.javaClass.simpleName}", Toast.LENGTH_SHORT).show() }
            }
        }
    }

    fun close() = exec.shutdown()
}

/** A button on an IR remote. */
class IrKey(val label: String, val signal: IrSignal, val repeat: Boolean = false)

object IrLayouts {
    private fun sony12(c: Int) = IrCodes.sony(12, 1, c)
    private fun sony15(d: Int, c: Int) = IrCodes.sony(15, d, c)
    private fun onkyo(c: Int) = IrCodes.nec(210, 109, c)
    private fun onkyo108(c: Int) = IrCodes.nec(210, 108, c)

    class Layout(
        val power: IrSignal,
        val up: IrSignal, val down: IrSignal, val left: IrSignal, val right: IrSignal, val ok: IrSignal,
        val rows: List<List<IrKey>>,
    )

    fun of(kind: IrKind): Layout = when (kind) {
        IrKind.SONY_TV -> Layout(
            power = sony12(21),
            up = sony12(116), down = sony12(117), left = sony12(52), right = sony12(51), ok = sony12(101),
            rows = listOf(
                listOf(IrKey("返回", sony15(151, 35)), IrKey("主頁", sony12(96)), IrKey("輸入", sony12(37))),
                listOf(IrKey("音量−", sony12(19), true), IrKey("靜音", sony12(20)), IrKey("音量+", sony12(18), true)),
                listOf(IrKey("頻道−", sony12(17), true), IrKey("⏯", sony15(151, 26)), IrKey("頻道+", sony12(16), true)),
                listOf(IrKey("HDMI 1", sony15(26, 90)), IrKey("HDMI 2", sony15(26, 91)), IrKey("HDMI 3", sony15(26, 92)), IrKey("HDMI 4", sony15(26, 93))),
            ),
        )
        IrKind.ONKYO_AMP -> Layout(
            power = onkyo(4),
            up = onkyo(130), down = onkyo(131), left = onkyo(132), right = onkyo(133), ok = onkyo(151),
            rows = listOf(
                listOf(IrKey("返回", onkyo108(84)), IrKey("設定", onkyo108(83)), IrKey("待機", onkyo108(71))),
                listOf(IrKey("音量−", onkyo(3), true), IrKey("靜音", onkyo(5)), IrKey("音量+", onkyo(2), true)),
                listOf(IrKey("◀ 輸入", onkyo108(31)), IrKey("輸入 ▶", onkyo108(30))),
            ),
        )
        IrKind.HITACHI_AC -> throw IllegalArgumentException("A/C uses its own screen")
    }
}
