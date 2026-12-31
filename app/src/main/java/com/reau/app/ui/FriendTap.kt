package com.reau.app.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.reau.app.ui.theme.LocalREauDark

/** One tap on "Tell a friend": [over] is told when it is answered, whatever came of it, and nothing is opened for it once it is dropped. Main thread only. */
class FriendTap internal constructor(private val over: (FriendTap) -> Unit) {
    var wanted = true
        private set

    fun drop() {
        wanted = false
    }

    fun end() = over(this)
}

/**
 * One thing made and handed over at a time: [work] makes it away from the main thread and [later] takes it back there, where [once] is called too. A tap that comes
 * while another is on its way is answered with nothing; but when that other was dropped, the new one waits for it to be out of the way and is served then. After a
 * handing over it stays busy until [settle] runs what it is given, a moment later, when the other window has covered the button.
 */
internal class FriendSend(private val work: (() -> Unit) -> Unit, private val later: (() -> Unit) -> Unit, private val settle: (() -> Unit) -> Unit) {
    private var current: FriendTap? = null
    private var next: (() -> Unit)? = null

    /** [hand] is given what [make] made, or null when it failed, for whatever reason; it is not called for a dropped [tap]. */
    fun <T> once(tap: FriendTap, make: () -> T, hand: (T?) -> Unit) {
        val before = current
        when {
            !tap.wanted -> tap.end()
            before == null -> start(tap, make, hand)
            !before.wanted -> next = { once(tap, make, hand) }
            else -> tap.end()
        }
    }

    private fun <T> start(tap: FriendTap, make: () -> T, hand: (T?) -> Unit) {
        current = tap
        fun answer(made: T?) {
            val wanted = tap.wanted
            try {
                if (wanted) hand(made)
            } finally {
                tap.end()
                if (wanted) settle(::free) else free()
            }
        }
        // A thread that cannot be started leaves the message alone, as a picture that fails does.
        runCatching {
            work {
                val made = runCatching(make).getOrNull()
                later { answer(made) }
            }
        }.onFailure { answer(null) }
    }

    private fun free() {
        current = null
        next.also { next = null }?.invoke()
    }
}

/** "Tell a friend" as its row sees it: [waiting] from the tap until it is answered, and [tell] is the tap. */
internal class FriendAsking(val waiting: Boolean, val tell: () -> Unit)

/**
 * [share] for the sheet's row, with the theme in force. The tap is dropped when the sheet goes and when REau is left (the screen is paused), so that Android's share
 * window does not come up over something else.
 */
@Composable
internal fun rememberFriend(share: (Context, Boolean, FriendTap) -> Unit): FriendAsking {
    val context = LocalContext.current
    val dark = LocalREauDark.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var asked by remember { mutableStateOf<FriendTap?>(null) }
    DisposableEffect(lifecycle) {
        fun drop() {
            asked?.drop()
            asked = null
        }
        val left = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) drop() }
        lifecycle.addObserver(left)
        onDispose {
            lifecycle.removeObserver(left)
            drop()
        }
    }
    return FriendAsking(asked != null) {
        val tap = FriendTap { if (asked === it) asked = null }
        asked = tap
        share(context, dark, tap)
    }
}
