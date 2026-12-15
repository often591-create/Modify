package com.often591.modify.tv.core

/** One IR transmission: carrier frequency and alternating mark/space durations in microseconds. */
class IrSignal(val frequency: Int, val pattern: IntArray) {
    /** IRremoteESP8266-style text form, used by tests. */
    fun describe(): String = buildString {
        append("f").append(frequency).append("d33")
        pattern.forEachIndexed { i, v -> append(if (i % 2 == 0) "m" else "s").append(v) }
    }
}

private class PatternBuilder {
    val list = ArrayList<Int>()
    fun mark(us: Int) { if (list.size % 2 == 1) list[list.size - 1] += us else list.add(us) }
    fun space(us: Int) { if (list.size % 2 == 0) { if (list.isNotEmpty()) list[list.size - 1] += us } else list.add(us) }
    fun total() = list.sum()
    fun build() = list.toIntArray()
}

object IrCodes {
    // ---------- Sony SIRC ----------
    private const val SONY_HDR = 2400
    private const val SONY_ONE = 1200
    private const val SONY_ZERO = 600
    private const val SONY_SPACE = 600
    private const val SONY_FRAME = 45000

    /** Sends [data] MSB first, [nbits] long, 3 times (like a real Sony remote). */
    fun sonyRaw(data: Long, nbits: Int, repeats: Int = 3): IrSignal {
        val p = PatternBuilder()
        repeat(repeats) {
            val start = p.total()
            p.mark(SONY_HDR); p.space(SONY_SPACE)
            for (i in nbits - 1 downTo 0) {
                p.mark(if ((data shr i) and 1L == 1L) SONY_ONE else SONY_ZERO)
                p.space(SONY_SPACE)
            }
            val used = p.total() - start
            p.space(maxOf(SONY_FRAME - used, 0))
        }
        return IrSignal(40000, p.build())
    }

    /** Sony SIRC command: 7-bit [command] then [device] (5 bits for 12-bit, 8 for 15-bit), LSB first. */
    fun sony(nbits: Int, device: Int, command: Int): IrSignal {
        val value = (command.toLong() and 0x7F) or (device.toLong() shl 7)
        var reversed = 0L
        for (i in 0 until nbits) if ((value shr i) and 1L == 1L) reversed = reversed or (1L shl (nbits - 1 - i))
        return sonyRaw(reversed, nbits)
    }

    // ---------- NEC ----------
    private const val NEC_HDR_MARK = 8960
    private const val NEC_HDR_SPACE = 4480
    private const val NEC_BIT = 560
    private const val NEC_ONE = 1680
    private const val NEC_ZERO = 560
    private const val NEC_FRAME = 108000

    /** Sends [data] MSB first (IRremoteESP8266 order). */
    fun necRaw(data: Long, nbits: Int = 32): IrSignal {
        val p = PatternBuilder()
        p.mark(NEC_HDR_MARK); p.space(NEC_HDR_SPACE)
        for (i in nbits - 1 downTo 0) {
            p.mark(NEC_BIT)
            p.space(if ((data shr i) and 1L == 1L) NEC_ONE else NEC_ZERO)
        }
        p.mark(NEC_BIT)
        p.space(maxOf(NEC_FRAME - p.total(), 0))
        return IrSignal(38000, p.build())
    }

    /** NEC: bytes [device, subdevice (or ~device), command, ~command], each LSB first. */
    fun nec(device: Int, subdevice: Int, command: Int): IrSignal {
        val bytes = intArrayOf(device and 0xFF, if (subdevice < 0) device.inv() and 0xFF else subdevice and 0xFF,
            command and 0xFF, command.inv() and 0xFF)
        var data = 0L
        for (b in bytes) for (i in 0 until 8) data = (data shl 1) or ((b shr i) and 1).toLong()
        return necRaw(data)
    }

    // ---------- Hitachi A/C ----------

    /** Sends [bytes] LSB first per byte with the given timings. */
    internal fun bytesLsb(
        freq: Int, leader: Pair<Int, Int>?, hdrMark: Int, hdrSpace: Int,
        bitMark: Int, oneSpace: Int, zeroSpace: Int, gap: Int, bytes: ByteArray,
    ): IrSignal {
        val p = PatternBuilder()
        leader?.let { p.mark(it.first); p.space(it.second) }
        p.mark(hdrMark); p.space(hdrSpace)
        for (b in bytes) for (i in 0 until 8) {
            p.mark(bitMark)
            p.space(if ((b.toInt() shr i) and 1 == 1) oneSpace else zeroSpace)
        }
        p.mark(bitMark)
        p.space(gap)
        return IrSignal(freq, p.build())
    }
}

/**
 * Hitachi air-conditioner messages (ported from IRremoteESP8266's ir_Hitachi.cpp).
 * Each message carries the whole state, built the way IRremoteESP8266's IRac does it.
 */
object HitachiAc {
    enum class Variant(val label: String, val length: Int) {
        AC344("格式 A（RF07T / RF11T 遙控器，臺灣機型常見）", 43),
        AC264("格式 B（RAR-2P2 遙控器）", 33),
        AC424("格式 C（RAR-8P2 遙控器）", 53),
        AC296("格式 D（RAR-3U3 遙控器）", 37),
    }

    enum class Mode { COOL, DRY, FAN, HEAT, AUTO }
    enum class Fan { AUTO, QUIET, LOW, MEDIUM, HIGH, MAX }

    fun modes(v: Variant) = if (v == Variant.AC296) listOf(Mode.COOL, Mode.DRY, Mode.HEAT, Mode.AUTO)
    else listOf(Mode.COOL, Mode.DRY, Mode.FAN, Mode.HEAT)

    fun fans(v: Variant) = when (v) {
        Variant.AC264 -> listOf(Fan.AUTO, Fan.QUIET, Fan.MEDIUM, Fan.HIGH)
        Variant.AC296 -> listOf(Fan.AUTO, Fan.QUIET, Fan.LOW, Fan.MEDIUM, Fan.HIGH)
        else -> listOf(Fan.AUTO, Fan.QUIET, Fan.LOW, Fan.MEDIUM, Fan.HIGH, Fan.MAX)
    }

    fun maxTemp(v: Variant) = if (v == Variant.AC296) 31 else 32
    const val MIN_TEMP = 16

    private fun invertPairs(raw: ByteArray, from: Int) {
        var i = from
        while (i + 1 < raw.size) { raw[i + 1] = raw[i].toInt().inv().toByte(); i += 2 }
    }

    private fun u(raw: ByteArray, i: Int) = raw[i].toInt() and 0xFF
    private fun set(raw: ByteArray, i: Int, v: Int) { raw[i] = v.toByte() }

    /** Raw state bytes (with inverted pairs) for a fresh remote set to these values. */
    fun state(v: Variant, power: Boolean, mode: Mode, temp: Int, fan: Fan): ByteArray =
        if (v == Variant.AC296) state296(power, mode, temp, fan) else state424Family(v, power, mode, temp, fan)

    // --- AC424 / AC344 / AC264 share one layout ---
    private class S424(val v: Variant) {
        val raw = ByteArray(53)
        var prevTemp = 0

        var fTemp: Int get() = (u(raw, 13) shr 2) and 0x3F
            set(t) = set(raw, 13, (u(raw, 13) and 0x03) or ((t and 0x3F) shl 2))
        var fMode: Int get() = u(raw, 25) and 0x0F
            set(m) = set(raw, 25, (u(raw, 25) and 0xF0) or (m and 0x0F))
        var fFan: Int get() = (u(raw, 25) shr 4) and 0x0F
            set(f) = set(raw, 25, (u(raw, 25) and 0x0F) or ((f and 0x0F) shl 4))
        var fPower: Boolean get() = (u(raw, 27) shr 4) and 1 == 1
            set(p) = set(raw, 27, (u(raw, 27) and 0xEF) or (if (p) 0x10 else 0))
        var button: Int get() = u(raw, 11)
            set(b) = set(raw, 11, b)

        fun setTemp(c: Int, setPrevious: Boolean = true) {
            val t = c.coerceIn(16, 32)
            fTemp = t
            if (prevTemp > t) button = 0x43 else if (prevTemp < t) button = 0x44
            if (setPrevious) prevTemp = t
        }

        fun setFan(speed: Int) {
            if (v == Variant.AC264) {
                fFan = if (speed in setOf(1, 3, 4, 5)) speed else 5
                return
            }
            var newSpeed = maxOf(speed, 1)
            var fanMax = 6
            if (fMode == 5 && speed == 5) fanMax = 5
            else if (fMode == 5) fanMax = 2
            else if (fMode == 1 && speed == 5) newSpeed = 1
            newSpeed = minOf(newSpeed, fanMax)
            if (newSpeed != fFan) button = 0x42
            fFan = newSpeed
            set(raw, 9, 0x92); set(raw, 29, 0x00)
            if (newSpeed == 1) set(raw, 9, 0x98)
            if (newSpeed == 6) { set(raw, 9, 0xA9); set(raw, 29, 0x30) }
        }

        fun setMode(m: Int) {
            var newMode = m
            when (m) {
                1 -> setTemp(27, false)
                3, 5, 6 -> {}
                else -> newMode = 3
            }
            fMode = newMode
            if (newMode != 1) setTemp(prevTemp)
            setFan(fFan)
            button = 0x13
        }

        fun setPower(p: Boolean) { fPower = p; button = 0x13 }

        fun reset() {
            raw.fill(0)
            set(raw, 0, 0x01); set(raw, 1, 0x10); set(raw, 3, 0x40); set(raw, 5, 0xFF); set(raw, 7, 0xCC)
            set(raw, 27, 0xE1); set(raw, 33, 0x80); set(raw, 35, 0x03); set(raw, 37, 0x01); set(raw, 39, 0x88)
            for (i in listOf(45, 47, 49, 51)) set(raw, i, 0xFF)
            setTemp(23); setPower(true); setMode(3); setFan(5)
            when (v) {
                Variant.AC344 -> { set(raw, 37, 0x00); set(raw, 39, 0x00) }
                Variant.AC264 -> { set(raw, 9, 0x92); set(raw, 27, 0xC1) }
                else -> {}
            }
        }
    }

    private fun nativeMode424(m: Mode) = when (m) { Mode.COOL -> 3; Mode.DRY -> 5; Mode.FAN -> 1; Mode.HEAT -> 6; Mode.AUTO -> 3 }
    private fun nativeFan424(f: Fan) = when (f) {
        Fan.QUIET -> 1; Fan.LOW -> 2; Fan.MEDIUM -> 3; Fan.HIGH -> 4; Fan.AUTO -> 5; Fan.MAX -> 6
    }

    private fun state424Family(v: Variant, power: Boolean, mode: Mode, temp: Int, fan: Fan): ByteArray {
        val s = S424(v)
        s.reset()
        s.setMode(nativeMode424(mode))
        s.setTemp(temp)
        s.setFan(nativeFan424(fan))
        s.setPower(power)
        val out = s.raw.copyOf(v.length)
        invertPairs(out, 3)
        return out
    }

    // --- AC296 ---
    private fun state296(power: Boolean, mode: Mode, temp: Int, fan: Fan): ByteArray {
        val raw = ByteArray(37)
        fun setTempField(t: Int) = set(raw, 13, (u(raw, 13) and 0x83) or ((t and 0x1F) shl 2))
        fun getMode() = u(raw, 25) and 0x0F
        fun setTemp(c: Int) = setTempField(if (getMode() == 7) 1 else c.coerceIn(16, 31))
        fun setMode(m: Int) {
            val mm = if (m in setOf(6, 3, 5, 9, 7)) m else 7
            set(raw, 25, (u(raw, 25) and 0xF0) or mm)
            setTemp((u(raw, 13) shr 2) and 0x1F)
        }
        fun setFan(f: Int) = set(raw, 25, (u(raw, 25) and 0x8F) or ((f.coerceIn(1, 5) and 0x07) shl 4))
        fun setPower(p: Boolean) = set(raw, 27, (u(raw, 27) and 0xEF) or (if (p) 0x10 else 0))

        set(raw, 0, 0x01); set(raw, 1, 0x10); set(raw, 2, 0x00)
        set(raw, 3, 0x40); set(raw, 5, 0xFF); set(raw, 7, 0xCC); set(raw, 9, 0x92); set(raw, 11, 0x43)
        set(raw, 27, 0xF1); set(raw, 35, 0x03)
        setTemp(24); setMode(6); setFan(5)
        invertPairs(raw, 3)

        setMode(when (mode) { Mode.COOL -> 3; Mode.HEAT -> 6; Mode.DRY -> 5; else -> 7 })
        setTemp(temp)
        setFan(when (fan) { Fan.QUIET -> 1; Fan.LOW -> 2; Fan.MEDIUM -> 3; Fan.HIGH, Fan.MAX -> 4; Fan.AUTO -> 5 })
        setPower(power)
        invertPairs(raw, 3)
        return raw
    }

    fun signal(v: Variant, state: ByteArray): IrSignal = when (v) {
        Variant.AC424 -> IrCodes.bytesLsb(38000, 29784 to 49290, 3416, 1604, 463, 1208, 372, 100000, state)
        else -> IrCodes.bytesLsb(38000, null, 3300, 1700, 400, 1250, 500, 100000, state)
    }

    fun signal(v: Variant, power: Boolean, mode: Mode, temp: Int, fan: Fan) = signal(v, state(v, power, mode, temp, fan))
}
