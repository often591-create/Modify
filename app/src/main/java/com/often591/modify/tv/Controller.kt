package com.often591.modify.tv

import android.content.Context
import com.often591.modify.tv.core.AppleTvCredentials
import com.often591.modify.tv.core.AtvButton
import com.often591.modify.tv.core.CompanionClient
import com.often591.modify.tv.core.GKey
import com.often591.modify.tv.core.GoogleTvRemote
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

enum class Btn { POWER, HOME, BACK, UP, DOWN, LEFT, RIGHT, OK, PLAY_PAUSE, VOL_UP, VOL_DOWN, MUTE, MENU }

/** Common remote interface for both TV types. All network work runs on one background thread. */
abstract class Controller {
    protected val exec = Executors.newSingleThreadScheduledExecutor()
    var onStatus: ((String) -> Unit)? = null

    abstract val supported: Set<Btn>
    protected abstract fun open()
    protected abstract fun isOpen(): Boolean
    protected abstract fun shutdown()

    @Volatile private var closed = false

    protected fun enqueue(action: () -> Unit) {
        if (closed) return
        try {
            exec.execute { if (!closed) action() }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            if (!closed) throw e
        }
    }

    fun connect() = enqueue { ensure() }
    private val retrying = java.util.concurrent.atomic.AtomicBoolean(false)
    fun reconnect() {
        if (!retrying.compareAndSet(false, true)) return
        enqueue {
            try {
                shutdown()
                if (!closed) ensure()
            } finally { retrying.set(false) }
        }
    }

    protected fun ensure(): Boolean {
        if (isOpen()) return true
        onStatus?.invoke("連線中…")
        return try {
            open()
            onStatus?.invoke("已連線")
            true
        } catch (e: Exception) {
            shutdown()
            onStatus?.invoke("連線失敗：${e.message ?: e.javaClass.simpleName}")
            false
        }
    }

    /** Reconnect before sending. A failed send may already have reached the TV. */
    protected fun send(action: () -> Unit) = enqueue {
        if (!ensure() || closed) return@enqueue
        try {
            action()
        } catch (e: Exception) {
            shutdown()
            if (!closed) onStatus?.invoke("連線中斷，請重新連線")
        }
    }

    abstract fun down(b: Btn)
    abstract fun up(b: Btn)

    @Synchronized fun close() {
        if (closed) return
        closed = true
        onStatus = null
        // Shut down on the controller queue, after any already executing key handler.
        exec.execute {
            try { shutdown() } finally { exec.shutdown() }
        }
    }

    companion object {
        fun create(ctx: Context, d: Device): Controller = when (d.type) {
            TvType.APPLE -> AppleController(d)
            TvType.GOOGLE -> GoogleController(ctx.applicationContext, d)
        }
    }
}

class AppleController(private val d: Device) : Controller() {
    private var client: CompanionClient? = null
    private var asleep = false
    override val supported = Btn.values().toSet() - Btn.MUTE - Btn.MENU

    override fun open() {
        val creds = AppleTvCredentials.parse(d.credentials!!)
        val c = CompanionClient(d.host, d.port, BcCrypto)
        client = c
        c.verify(creds)
        c.startSession(creds, "Android 遙控器")
        c.onDisconnected = { enqueue { if(client===c)onStatus?.invoke("連線已斷開，按任意鍵重連") } }
    }

    override fun isOpen() = client?.connected == true
    override fun shutdown() { client?.close(); client = null }

    private fun map(b: Btn): AtvButton? = when (b) {
        Btn.UP -> AtvButton.UP; Btn.DOWN -> AtvButton.DOWN
        Btn.LEFT -> AtvButton.LEFT; Btn.RIGHT -> AtvButton.RIGHT
        Btn.OK -> AtvButton.SELECT; Btn.BACK -> AtvButton.MENU
        Btn.HOME -> AtvButton.HOME; Btn.PLAY_PAUSE -> AtvButton.PLAY_PAUSE
        Btn.VOL_UP -> AtvButton.VOLUME_UP; Btn.VOL_DOWN -> AtvButton.VOLUME_DOWN
        else -> null
    }

    override fun down(b: Btn) {
        if (b == Btn.POWER) {
            send {
                val target = if (asleep) AtvButton.WAKE else AtvButton.SLEEP
                client!!.press(target, true)
                Thread.sleep(50)
                client!!.press(target, false)
                asleep = !asleep
            }
            return
        }
        val m = map(b) ?: return
        send { client!!.press(m, true) }
    }

    override fun up(b: Btn) {
        val m = map(b) ?: return
        send { client!!.press(m, false) }
    }
}

class GoogleController(private val ctx: Context, private val d: Device) : Controller() {
    private var remote: GoogleTvRemote? = null
    private val pending = HashMap<Btn, ScheduledFuture<*>>()
    private val longActive = HashSet<Btn>()
    override val supported = Btn.values().toSet()

    override fun open() {
        val r = GoogleTvRemote(d.host, IdentityStore.get(ctx), d.credentials ?: error("請重新配對電視"))
        remote = r
        r.onDisconnected = { enqueue { if(remote===r)onStatus?.invoke("連線已斷開，按任意鍵重連") } }
        r.connect()
    }

    override fun isOpen() = remote?.connected == true
    override fun shutdown() {
        pending.values.forEach { it.cancel(false) }
        pending.clear()
        longActive.clear()
        remote?.close()
        remote = null
    }

    private fun code(b: Btn) = when (b) {
        Btn.POWER -> GKey.POWER; Btn.HOME -> GKey.HOME; Btn.BACK -> GKey.BACK
        Btn.UP -> GKey.UP; Btn.DOWN -> GKey.DOWN; Btn.LEFT -> GKey.LEFT; Btn.RIGHT -> GKey.RIGHT
        Btn.OK -> GKey.CENTER; Btn.PLAY_PAUSE -> GKey.PLAY_PAUSE
        Btn.VOL_UP -> GKey.VOLUME_UP; Btn.VOL_DOWN -> GKey.VOLUME_DOWN
        Btn.MUTE -> GKey.MUTE; Btn.MENU -> GKey.SETTINGS
    }

    // Short tap -> SHORT; held > 500 ms -> START_LONG ... END_LONG (like the real remote).
    override fun down(b: Btn) {
        enqueue {
            pending.remove(b)?.cancel(false)
            pending[b] = exec.schedule({
                pending.remove(b)
                longActive.add(b)
                send { remote!!.key(code(b), GKey.START_LONG) }
            }, 500, TimeUnit.MILLISECONDS)
        }
    }

    override fun up(b: Btn) {
        enqueue {
            if (longActive.remove(b)) {
                send { remote!!.key(code(b), GKey.END_LONG) }
            } else {
                val tap = pending.remove(b) ?: return@enqueue
                tap.cancel(false)
                send { remote!!.key(code(b), GKey.SHORT) }
            }
        }
    }
}
