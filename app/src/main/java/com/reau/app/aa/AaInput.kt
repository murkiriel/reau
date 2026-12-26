// Copied from OpenCfMoto (AGPL-3.0): app/src/main/java/dev/zanderp/opencfmoto/aa/AaInput.kt.
// Changes: package; the multi-touch part left out (one finger, from the phone's screen); the transport is a send
// function and the clock is given, so the JVM tests read back what goes out; the keycodes live in
// ServiceDiscoveryResponse, which announces them; RideDiagnostics through the log function.
// OpenCfMoto ported it from headunit-revived (AGPLv3).
package com.reau.app.aa

import com.reau.app.aa.proto.Input

/**
 * Sends keys and the rotary wheel to Android Auto over the INPUT channel: the dash's
 * joystick drives Android Auto's focus, so the rider can leave the split screen, open the app list and pick Waze
 * without touching the phone. Android Auto acts on keys announced in service discovery
 * ([ServiceDiscoveryResponse.SUPPORTED_KEYCODES]); announcing the scroll wheel is what makes it draw a focus.
 */
class AaInput(
    private val send: (AapMessage) -> Unit,
    private val clockUs: () -> Long = { android.os.SystemClock.elapsedRealtimeNanos() / 1000 },
    private val log: (String) -> Unit,
    /**
     * The clock of the touches, in microseconds of wall-clock time (what the open-source head units send): the keys and the
     * wheel keep [clockUs] (time since boot), which they have always worked with. A navigation app inside Android Auto
     * may ignore a touch stamped with the time since boot; nothing in REau compares these stamps with any other time.
     */
    private val touchClockUs: () -> Long = { System.currentTimeMillis() * 1000 },
    /** The session asked for the high resolution: a finger's point, given in the 800×480, is taken to the frame's usable area here ([AaHighRes.touch]). */
    private val highRes: Boolean = false,
) {
    /** One key press (down, then up). */
    fun sendKey(keycode: Int) {
        runCatching {
            sendKeyReport(keycode, down = true)
            sendKeyReport(keycode, down = false)
        }.onSuccess { log("key $keycode sent to Android Auto") }.onFailure { log("key $keycode failed: $it") }
    }

    /** One click of the rotary knob: -1 back (previous item), +1 forward (next item). */
    fun sendScroll(delta: Int) {
        runCatching {
            val rel = Input.RelativeEvent.newBuilder()
                .addData(Input.RelativeEvent_Rel.newBuilder().setKeycode(ServiceDiscoveryResponse.KEY_SCROLL_WHEEL).setDelta(delta).build())
                .build()
            val report = Input.InputReport.newBuilder().setTimestamp(clockUs()).setRelativeEvent(rel).build()
            send(AapMessage(Channel.ID_INP, Input.MsgType.EVENT_VALUE, report))
        }.onSuccess { log("wheel $delta sent to Android Auto") }.onFailure { log("wheel $delta failed: $it") }
    }

    /**
     * One finger on Android Auto's announced touch screen (only with the phone touch switched
     * on), at ([x], [y]) in the video's pixels. Always pointer 0: the phone's screen sends one finger.
     */
    fun sendTouch(action: PhoneTouch.Action, x: Int, y: Int) {
        runCatching {
            val pointer = Input.TouchEvent.Pointer.newBuilder().setX(AaHighRes.touch(highRes, x)).setY(AaHighRes.touch(highRes, y)).setPointerId(0).build()
            val code = when (action) {
                PhoneTouch.Action.DOWN -> Input.TouchEvent.PointerAction.TOUCH_ACTION_DOWN
                PhoneTouch.Action.MOVE -> Input.TouchEvent.PointerAction.TOUCH_ACTION_MOVE
                PhoneTouch.Action.UP -> Input.TouchEvent.PointerAction.TOUCH_ACTION_UP
                // A touch taken back, as Android's own (MotionEvent.ACTION_CANCEL): never a click nor a drag
                PhoneTouch.Action.CANCEL -> Input.TouchEvent.PointerAction.TOUCH_ACTION_CANCEL
            }
            val touch = Input.TouchEvent.newBuilder().addPointerData(pointer).setActionIndex(0).setAction(code).build()
            val report = Input.InputReport.newBuilder().setTimestamp(touchClockUs()).setTouchEvent(touch).build()
            send(AapMessage(Channel.ID_INP, Input.MsgType.EVENT_VALUE, report))
        }.onSuccess { if (action != PhoneTouch.Action.MOVE) log("touch ${action.name.lowercase()} sent to Android Auto") }
            .onFailure { log("touch failed: $it") }
    }

    /**
     * The fingers of the Tripper Pod's full screen in one message: every finger with its own `pointer_id`, `action_index` the one the [action] is about; the actions go as they are (the pointer
     * down and up too, which the one-finger [sendTouch] never sends).
     */
    fun sendFingers(action: PodTouch.Action, actionIndex: Int, fingers: List<PodFingers.Finger>) {
        runCatching {
            val code = when (action) {
                PodTouch.Action.DOWN -> Input.TouchEvent.PointerAction.TOUCH_ACTION_DOWN
                PodTouch.Action.MOVE -> Input.TouchEvent.PointerAction.TOUCH_ACTION_MOVE
                PodTouch.Action.UP -> Input.TouchEvent.PointerAction.TOUCH_ACTION_UP
                PodTouch.Action.POINTER_DOWN -> Input.TouchEvent.PointerAction.TOUCH_ACTION_POINTER_DOWN
                PodTouch.Action.POINTER_UP -> Input.TouchEvent.PointerAction.TOUCH_ACTION_POINTER_UP
                PodTouch.Action.CANCEL -> Input.TouchEvent.PointerAction.TOUCH_ACTION_CANCEL
            }
            val touch = Input.TouchEvent.newBuilder().setActionIndex(actionIndex).setAction(code)
            for (f in fingers) touch.addPointerData(Input.TouchEvent.Pointer.newBuilder().setX(f.x).setY(f.y).setPointerId(f.id).build())
            val report = Input.InputReport.newBuilder().setTimestamp(touchClockUs()).setTouchEvent(touch.build()).build()
            send(AapMessage(Channel.ID_INP, Input.MsgType.EVENT_VALUE, report))
        }.onFailure { log("fingers failed: $it") }
    }

    private fun sendKeyReport(keycode: Int, down: Boolean) {
        val keyEvent = Input.KeyEvent.newBuilder()
            .addKeys(Input.Key.newBuilder().setKeycode(keycode).setDown(down).setMetastate(0).setLongpress(false).build())
            .build()
        val report = Input.InputReport.newBuilder().setTimestamp(clockUs()).setKeyEvent(keyEvent).build()
        send(AapMessage(Channel.ID_INP, Input.MsgType.EVENT_VALUE, report))
    }
}
