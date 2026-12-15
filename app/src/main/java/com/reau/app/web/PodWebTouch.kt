package com.reau.app.web

import com.reau.app.aa.PhoneTouch
import com.reau.app.aa.PodFingers
import com.reau.app.aa.PodTouch
import com.reau.app.aa.PodTouchOffsetReader
import com.reau.app.video.PodVideo
import com.reau.app.video.RectPx

/**
 * The browser's touch in the Tripper Pod's mode: a stroke of the page, in the pixels of the picture the browser sees ([WebPicture.forPod]), goes to Android Auto through the same conversion as a finger
 * on the full screen ([PodFingers]): the picture is the usable rectangle of the frame as the full screen shows it, so it is the whole of the "viewport" the finger is measured in, and the point lands in the
 * usable rectangle of the frame that was ANNOUNCED to Android Auto ([PodVideo.touchContent]) with the offset the debug build's key says ([com.reau.app.aa.PodTouchOffset]: NO_OFFSET unless changed).
 * One finger, with an id of its own, and a [PodFingers] of its own: the browser's stroke and a finger on the full screen never share a touch. The browser's strokes come from several threads, one at a time
 * ([WebStrokes] holds the lock), and the end of a session comes from another one, so every call is under this object's lock.
 *
 * A known limit, accepted: the browser's finger and the full screen's are two separate sets, each sent to Android Auto as the whole list of ITS fingers. If both touch at the very same time, Android Auto sees the
 * lists alternate, and the finger that is not in the last message is as if it had vanished with no UP. It happens only with someone at the phone and someone at the browser touching together, a rare case that
 * is not worth joining the two sets for.
 */
internal class PodWebTouch(
    /** The plan of the picture now: the usable rectangle that was announced. */
    private val plan: () -> PodVideo,
    /** The picture the browser sees: the size its points are in. */
    private val picture: () -> WebPicture,
    private val offset: PodTouchOffsetReader,
    /** Where the conversion goes: Android Auto's touch screen. */
    private val send: (PodFingers.Sent) -> Unit,
) {
    private val fingers = PodFingers()

    /** [touch], a point of the browser's picture, to Android Auto; what was sent, or null when nothing went (a touch that began off the picture, or no picture yet). */
    @Synchronized
    fun touched(touch: PhoneTouch.Sent): PodFingers.Sent? {
        val shown = picture()
        val viewport = RectPx(0, 0, shown.width, shown.height)
        // The centre of the pixel, as the page's point is the pixel under the pointer.
        val finger = PodTouch(
            actionOf(touch.action), 0,
            listOf(PodTouch.Pointer(FINGER_ID, touch.x + HALF_PIXEL, touch.y + HALF_PIXEL)),
        )
        val read = offset.forEvent(newTouch = finger.action == PodTouch.Action.DOWN && !fingers.down)
        return fingers.next(finger, viewport, plan().touchContent, read)?.also(send)
    }

    /** A new session of Android Auto knows none of the fingers: none of the old ones may move or lift in it. */
    @Synchronized
    fun reset() {
        fingers.reset()
    }

    companion object {
        /** The id of the browser's finger; the full screen's fingers have the ids Android gave them, small numbers. */
        const val FINGER_ID = 1_000
        private const val HALF_PIXEL = 0.5f

        fun actionOf(action: PhoneTouch.Action): PodTouch.Action = when (action) {
            PhoneTouch.Action.DOWN -> PodTouch.Action.DOWN
            PhoneTouch.Action.MOVE -> PodTouch.Action.MOVE
            PhoneTouch.Action.UP -> PodTouch.Action.UP
            PhoneTouch.Action.CANCEL -> PodTouch.Action.CANCEL
        }
    }
}
