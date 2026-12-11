package com.reau.app.pod

/**
 * The pod's BLE protocol, as frames of bytes: nothing here knows Bluetooth, Android Auto or the clock. Every frame is [FRAME_SIZE] bytes: the opcode,
 * 17 bytes of data and a CRC-16/CCITT-FALSE (polynomial 0x1021, initial value 0xFFFF, most significant bit first, no final XOR) of the first 18 bytes,
 * big-endian in the last two.
 *
 * What the phone sends: the handshake ([showPin] for a pod it has never paired with, [resume] for one it has), the PIN ([pin]), the clock
 * ([setTime]), the version ping ([pingVersion]), a call ([call]) and the screens ([screen]): the navigation frame `10 11`, the status frame (the same
 * opcode, a lone icon) and the compass. What the pod sends back is read by [parse].
 *
 * Choices where what was observed differs or is silent (each is the conservative one; a pod on the bench decides later):
 * - The navigation frame carries the maneuver icon in byte 2 and the proximity band in the high nibble of byte 6; bytes 8..10 are FF FF 41, the form
 *   a pod was seen to draw ([nav] documents the layout).
 * - The clock of [setTime] is 24 hours unless told otherwise.
 * - A reply with a bad CRC is [PodReply.Corrupt] only when it is a whole frame; a short reply is read by its opcode, without a CRC to check.
 */
@Suppress("TooManyFunctions") // one small builder per frame of the protocol; splitting them would only scatter the same thing
object PodProtocol {
    const val FRAME_SIZE = 20
    private const val BODY_SIZE = 18

    const val OP_PING_VERSION = 0x03
    const val OP_NAV = 0x10
    const val NAV_KIND = 0x11
    const val OP_PIN = 0x20
    const val OP_HANDSHAKE = 0x21
    const val OP_CALL = 0x40
    const val OP_SET_TIME = 0x50

    // The first byte of what the pod sends.
    const val RX_NACK = 0x02
    const val RX_VERSION = 0x03
    const val RX_NAV_ACK = 0x10
    const val RX_AUTH = 0x20
    const val RX_SESSION = 0x21
    const val RX_SERIAL = 0x30
    const val RX_TIME_ACK = 0x50

    /** The longest PIN: the pod shows six digits. */
    const val PIN_MAX = 6

    private const val CRC_INIT = 0xFFFF
    private const val CRC_POLY = 0x1021
    private const val BYTE = 0xFF
    private const val SHIFT_BYTE = 8
    private const val BITS = 8
    private const val TOP_BIT = 0x8000
    private const val MASK16 = 0xFFFF

    private const val NIGHT_BIT = 0x01
    private const val NIBBLE = 4
    private const val NIBBLE_MAX = 0x0F
    private const val NAV_FILLER = 0xFF
    private const val NAV_TAG = 0x41
    private const val COMPASS_ICON = 0x41
    private const val STATUS_NEXT = 0xFF
    private const val NO_BOTTOM = 0xFF
    private const val MAX_HOUR = 23
    private const val MAX_MINUTE = 59
    private const val HOURS_12 = 12
    private const val SIX_BITS = 0x3F
    private const val FLAG_AM = 0x40
    private const val FLAG_PM = 0x80
    private const val MAX_REMAINING_HOURS = 255
    private const val FEET_PER_METRE = 3.28084
    private const val METRES_PER_KM_TENTH = 100.0
    private const val METRES_PER_MILE_TENTH = 160.9344
    private const val FEET_LIMIT = 550
    private const val ONE_KM = 1_000
    private const val VERSION_BYTES = 2
    private const val SERIAL_FIRST = 1
    private const val SERIAL_LAST = 8

    /** CRC-16/CCITT-FALSE of `data[from until to]`. */
    fun crc16(data: ByteArray, from: Int = 0, to: Int = data.size): Int {
        var crc = CRC_INIT
        for (i in from until to) {
            crc = crc xor ((data[i].toInt() and BYTE) shl SHIFT_BYTE)
            repeat(BITS) { crc = if (crc and TOP_BIT != 0) (crc shl 1) xor CRC_POLY else crc shl 1 }
            crc = crc and MASK16
        }
        return crc
    }

    /** [body] (at most 18 bytes, padded with zeros) as a whole frame with its CRC. */
    fun seal(body: ByteArray): ByteArray {
        require(body.size <= BODY_SIZE) { "a frame body is at most $BODY_SIZE bytes, not ${body.size}" }
        val frame = ByteArray(FRAME_SIZE)
        body.copyInto(frame)
        val crc = crc16(frame, 0, BODY_SIZE)
        frame[BODY_SIZE] = (crc shr SHIFT_BYTE).toByte()
        frame[BODY_SIZE + 1] = crc.toByte()
        return frame
    }

    /** Whether [frame] is a whole frame whose CRC is right. */
    fun isValid(frame: ByteArray): Boolean {
        if (frame.size != FRAME_SIZE) return false
        val stored = ((frame[BODY_SIZE].toInt() and BYTE) shl SHIFT_BYTE) or (frame[BODY_SIZE + 1].toInt() and BYTE)
        return crc16(frame, 0, BODY_SIZE) == stored
    }

    private fun body(vararg bytes: Int): ByteArray = ByteArray(bytes.size) { bytes[it].toByte() }

    /** The handshake for a pod the phone has not paired with: the pod shows a PIN. */
    fun showPin(): ByteArray = seal(body(OP_HANDSHAKE, 1))

    /** The handshake for a pod the phone has paired with before. */
    fun resume(): ByteArray = seal(body(OP_HANDSHAKE, 0))

    /** The version ping: the pod answers with its version. */
    fun pingVersion(): ByteArray = seal(body(OP_PING_VERSION))

    /** The PIN the pod shows ([digits], 1 to [PIN_MAX] digits) as ASCII in bytes 1 to 6. */
    fun pin(digits: String): ByteArray {
        require(isValidPin(digits)) { "a PIN is 1 to $PIN_MAX digits" }
        return seal(byteArrayOf(OP_PIN.toByte()) + digits.toByteArray(Charsets.US_ASCII))
    }

    fun isValidPin(text: String): Boolean = text.length in 1..PIN_MAX && text.all { it in '0'..'9' }

    /**
     * The pod's clock. 24 hours ([PodClockFormat.H24]): byte 1 is the hour (0..23). 12 hours: the hour as 1..12 with a flag in the two high bits of
     * byte 1 (1 for AM, 2 for PM; noon and the afternoon are PM, midnight and the morning AM). Byte 2 is the minute. Out of range values are clamped.
     */
    fun setTime(hour: Int, minute: Int, format: PodClockFormat = PodClockFormat.H24): ByteArray {
        val h = hour.coerceIn(0, MAX_HOUR)
        val first = if (format == PodClockFormat.H24) h else meridiemByte(h)
        return seal(body(OP_SET_TIME, first, minute.coerceIn(0, MAX_MINUTE)))
    }

    /** The hour 1..12 with the AM flag (0x40) or the PM flag (0x80) in the high bits. */
    internal fun meridiemByte(hour24: Int): Int {
        val hour12 = if (hour24 % HOURS_12 == 0) HOURS_12 else hour24 % HOURS_12
        return (hour12 and SIX_BITS) or (if (hour24 >= HOURS_12) FLAG_PM else FLAG_AM)
    }

    /** `40 0N`: a call state. Only [PodCallState.RINGING] is known to be drawn; it is sent again every second while the call rings. */
    fun call(state: PodCallState): ByteArray = seal(body(OP_CALL, state.code))

    /** The frame of [screen], or null for [PodScreen.Clock] (which is the absence of frames). */
    fun screen(screen: PodScreen): ByteArray? = when (screen) {
        is PodScreen.Nav -> nav(screen)
        is PodScreen.Status -> status(screen)
        is PodScreen.Compass -> compass(screen)
        PodScreen.Clock -> null
    }

    /**
     * The navigation frame:
     * `10 11`, byte 2 the icon, 3..4 the distance (big-endian), 5 its unit, 6 the proximity band (high nibble) and day (0) or night (1) in the low
     * nibble, 7 the small arrow (FF for none), 8..9 FF FF, 10 0x41, 11..13 the bottom line, the rest zero.
     */
    fun nav(s: PodScreen.Nav): ByteArray {
        val bottom = bottomBytes(s.bottom)
        val value = s.distance.value.coerceIn(0, MASK16)
        return seal(
            body(
                OP_NAV, NAV_KIND, s.icon and BYTE, value shr SHIFT_BYTE, value and BYTE,
                s.distance.unit.code, (s.proximity.coerceIn(0, NIBBLE_MAX) shl NIBBLE) or night(s.night), s.next and BYTE,
                NAV_FILLER, NAV_FILLER, NAV_TAG, bottom[0], bottom[1], bottom[2],
            ),
        )
    }

    /** A lone icon, no distance: `10 11 icon 00 00 01 night FF`, the rest zero. */
    fun status(s: PodScreen.Status): ByteArray = seal(body(OP_NAV, NAV_KIND, s.icon and BYTE, 0, 0, PodUnit.METERS.code, night(s.night), STATUS_NEXT))

    /** The compass: icon 0x41, byte 7 and the bottom line FF, byte 14 the sector. */
    fun compass(s: PodScreen.Compass): ByteArray {
        val frame = body(OP_NAV, NAV_KIND, COMPASS_ICON, 0, 0, 0, night(s.night), STATUS_NEXT, 0, 0, 0, NO_BOTTOM, NO_BOTTOM, NO_BOTTOM, s.sector.code)
        return seal(frame)
    }

    private fun night(night: Boolean): Int = if (night) NIGHT_BIT else 0

    private fun bottomBytes(bottom: PodBottom): IntArray = when (bottom) {
        PodBottom.None -> intArrayOf(NO_BOTTOM, NO_BOTTOM, NO_BOTTOM)
        is PodBottom.Total -> {
            val value = bottom.distance.value.coerceIn(0, MASK16)
            intArrayOf(value shr SHIFT_BYTE, value and BYTE, bottom.distance.unit.code)
        }
        is PodBottom.Arrival -> {
            val hour = bottom.hour.coerceIn(0, MAX_HOUR)
            intArrayOf(if (bottom.twelveHour) meridiemByte(hour) else hour, bottom.minute.coerceIn(0, MAX_MINUTE), 0)
        }
        is PodBottom.Remaining -> intArrayOf(bottom.hours.coerceIn(0, MAX_REMAINING_HOURS), bottom.minutes.coerceIn(0, MAX_MINUTE), 0)
    }

    /**
     * [meters] as the pod's distance. Metric: metres up to 999, from a kilometre on tenths of a kilometre (22 900 m is 229, rounded to the nearest
     * tenth). Imperial: feet up to 550 of them, above that tenths of a mile. Negative is zero; the value never passes 65 535.
     */
    fun distanceOf(meters: Int, imperial: Boolean = false): PodDistance {
        val m = meters.coerceAtLeast(0)
        return when {
            imperial -> {
                val feet = m * FEET_PER_METRE
                if (feet <= FEET_LIMIT) PodDistance(Math.round(feet).toInt(), PodUnit.FEET)
                else PodDistance(Math.round(m / METRES_PER_MILE_TENTH).toInt().coerceAtMost(MASK16), PodUnit.MILE_TENTHS)
            }
            m < ONE_KM -> PodDistance(m, PodUnit.METERS)
            else -> PodDistance(Math.round(m / METRES_PER_KM_TENTH).toInt().coerceAtMost(MASK16), PodUnit.KM_TENTHS)
        }
    }

    private fun serialText(bytes: ByteArray): String =
        bytes.drop(SERIAL_FIRST).take(SERIAL_LAST).takeWhile { it.toInt() != 0 }.map { (it.toInt() and BYTE).toChar() }.joinToString("")

    /** [bytes] as what the pod says, by its first byte. */
    fun parse(bytes: ByteArray): PodReply {
        if (bytes.isEmpty()) return PodReply.Malformed
        if (bytes.size == FRAME_SIZE && !isValid(bytes)) return PodReply.Corrupt
        val op = bytes[0].toInt() and BYTE
        val second = if (bytes.size > 1) bytes[1].toInt() and BYTE else -1
        return when (op) {
            RX_NACK -> PodReply.Nack
            RX_NAV_ACK -> PodReply.NavAck
            RX_TIME_ACK -> PodReply.TimeAck
            RX_VERSION -> if (bytes.size > VERSION_BYTES) PodReply.Version(second, bytes[2].toInt() and BYTE) else PodReply.Malformed
            RX_AUTH -> if (second >= 0) PodReply.Auth(accepted = second == 1) else PodReply.Malformed
            RX_SESSION -> if (second >= 0) PodReply.Session(second) else PodReply.Malformed
            RX_SERIAL -> PodReply.Serial(serialText(bytes))
            else -> PodReply.Unknown(op)
        }
    }
}

/** What the pod sent back. */
sealed interface PodReply {
    /** The pod did not like the last frame. */
    data object Nack : PodReply

    /** The answer to the version ping: the two version bytes (BCD, "01.02" for 0x01 0x02). */
    data class Version(val major: Int, val minor: Int) : PodReply {
        val text: String get() = String.format(java.util.Locale.ROOT, "%02X.%02X", major, minor)
    }

    /** The pod took a navigation frame. */
    data object NavAck : PodReply

    /** The answer to the PIN: [accepted] when byte 1 is 1. */
    data class Auth(val accepted: Boolean) : PodReply

    /** The pod's answer to the handshake (its byte 1 is [state]). */
    data class Session(val state: Int) : PodReply

    /** The pod's serial, ASCII. */
    data class Serial(val text: String) : PodReply

    data object TimeAck : PodReply

    /** A first byte nobody knows. */
    data class Unknown(val opcode: Int) : PodReply

    /** A whole frame whose CRC is wrong. */
    data object Corrupt : PodReply

    /** Nothing readable: empty, or too short for what its opcode needs. */
    data object Malformed : PodReply
}
