package com.reau.app.web

/**
 * What the server says to the page in text messages: one small JSON, `{"state":"live","touch":true}`. The video
 * itself goes in binary messages. [State.LIVE]: Android Auto is on and the picture comes; [State.OFF]: Android Auto is off
 * and the page waits ("Android Auto desligado"). `touch` says whether the page may send touch: the page sends
 * nothing until it is told so, and the server ignores what it was not told to accept. With a [WebPicture] that is not the dash's 800x480 (the Tripper Pod mode's) the message also says
 * its size, `"w"` and `"h"`, which the page takes as the pixels of its touch; the dash mode's message has no such words and the page keeps its 800x480.
 */
object WebProtocol {
    enum class State(val wire: String) { LIVE("live"), OFF("off") }

    fun status(state: State, touch: Boolean, picture: WebPicture? = null): String =
        "{\"state\":\"${state.wire}\",\"touch\":$touch" + (picture?.let { ",\"w\":${it.width},\"h\":${it.height}" } ?: "") + "}"

    /** Sent once to a page that is on the phone itself: it gets the picture and no sound (the sound would go round through Android Auto). */
    const val SOUND_OFF = "{\"sound\":false}"
}
