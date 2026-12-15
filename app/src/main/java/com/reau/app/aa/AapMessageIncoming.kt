// Copied from OpenCfMoto (AGPL-3.0): app/src/main/java/dev/zanderp/opencfmoto/aa/AapMessageIncoming.kt, commit 0abbe2a.
// Changes: package only.
// Ported from headunit-revived (AGPLv3): aap/AapMessageIncoming.kt
package com.reau.app.aa

internal class AapMessageIncoming(header: EncryptedHeader, ba: ByteArrayWithLimit)
    : AapMessage(header.chan, header.flags.toByte(), typeOf(ba.data), PAYLOAD_OFFSET, ba.limit, ba.data) {

    internal class EncryptedHeader {
        var chan: Int = 0
        var flags: Int = 0
        var encLen: Int = 0
        var msgType: Int = 0
        var buf = ByteArray(SIZE)

        fun decode() {
            // Unsigned, as on the wire: a byte with its top bit set read as negative took a channel or flags the tables
            // do not know (audit of 20/10/2026).
            this.chan = buf[0].toInt() and 0xFF
            this.flags = buf[1].toInt() and 0xFF
            // Encoded length of bytes to be decrypted (minus 4/8 byte headers)
            this.encLen = Utils.bytesToInt(buf, 2, true)
        }

        companion object {
            const val SIZE = 4
        }
    }

    companion object {
        /**
         * The message in the frame, or null. [controlOnly], when given, is told of a TLS 1.3 frame with no application data at all
         * (only control records, [TlsFrameCodec.CONTROL_ONLY]): that frame is no failure and says nothing here; the reader asks it.
         * An empty plain text of any other kind (TLS 1.2) is "too short" and a failure, as it always was.
         */
        fun decrypt(header: EncryptedHeader, offset: Int, buf: ByteArray, ssl: AapSsl, controlOnly: ControlOnlyFrames? = null): AapMessage? {
            if (header.flags and 0x08 != 0x08) {
                AaLog.e(
                    "WRONG FLAG: enc_len: %d  chan: %d %s flags: 0x%02x  msg_type: 0x%02x %s",
                    header.encLen, header.chan, Channel.name(header.chan), header.flags, header.msgType,
                    MsgType.name(header.msgType, header.chan)
                )
                return null
            }

            val ba = ssl.decrypt(offset, header.encLen, buf) ?: return null

            if (ba.data === TlsFrameCodec.CONTROL_ONLY && controlOnly != null) return controlOnlyFrame(header, controlOnly)
            if (ba.data.size < minimumPayload(header)) {
                AaLog.e("Decrypted payload too short: " + ba.data.size)
                return null
            }

            val msg = AapMessageIncoming(header, ba)
            if (AaLog.LOG_VERBOSE) AaLog.d("RECV: %s", msg.toString())
            return msg
        }

        /**
         * What a frame of control records only becomes: nothing (it is told to [controlOnly]), except a middle or last piece of a message that is put back together here.
         * That one is still the piece that closes (or goes on with) the run before it, so it goes on as an empty piece instead of being skipped, which would leave the run
         * without its end (TRUNCATED_PREVIOUS, the frame lost). Only TLS 1.3 gets here.
         */
        private fun controlOnlyFrame(header: EncryptedHeader, controlOnly: ControlOnlyFrames): AapMessage? {
            if (isContinuationOfPieced(header)) return AapMessageIncoming(header, EMPTY_PIECE)
            controlOnly.mark()
            return null
        }

        /** What a continuation with no application data hands on: no bytes. */
        private val EMPTY_PIECE = ByteArrayWithLimit(ByteArray(0), 0)

        /** A piece of a split message (the first-piece bit clear) on a channel whose pieces are put back together here ([minimumPayload]). */
        private fun isContinuationOfPieced(header: EncryptedHeader): Boolean =
            header.chan in PIECED_CHANNELS && header.flags and FIRST_PIECE_FLAG == 0

        /** Where the message type starts inside the decrypted payload. */
        private const val PAYLOAD_OFFSET = 2

        /** Bit 0 of the flags: set on a whole message and on the first piece of a split one (flags 11 and 9), clear on 8 and 10. */
        private const val FIRST_PIECE_FLAG = 0x01

        /**
         * The fewest decrypted bytes a message can have: two, for the message type. A middle or last piece of a split
         * video frame (flags 8 and 10) is raw continuation, with no type, so its tail can be a single byte; refusing it
         * left the run without its end and broke the frame (TRUNCATED_PREVIOUS, then a keyframe asked for).
         */
        private fun minimumPayload(header: EncryptedHeader): Int = minimumPayload(header.chan, header.flags)

        /**
         * [minimumPayload] for [chan] and [flags]. The channels whose messages come in pieces and are put back together here, the video
         * and the music and phone channels of the cards ([AapCards]), take a one-byte continuation; any other channel still needs
         * its two type bytes. A music or phone card whose last piece had one byte was dropped with that piece, and the card never came.
         */
        internal fun minimumPayload(chan: Int, flags: Int): Int =
            if (chan in PIECED_CHANNELS && flags and FIRST_PIECE_FLAG == 0) 1 else 2

        private val PIECED_CHANNELS = setOf(Channel.ID_VID, Channel.ID_MPB, Channel.ID_PHONE)

        /** The message type is the first two bytes; a one-byte continuation has none. */
        private fun typeOf(data: ByteArray): Int = if (data.size >= 2) Utils.bytesToInt(data, 0, true) else 0
    }
}
