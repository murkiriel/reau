package com.reau.app.service

/**
 * How the pod mode's sides are let go: each step on its own, so that one that throws (the receiver's stop, say) does not keep the rest held ([ReleaseSteps]). The rider's pairing desk is
 * closed, Android Auto's receiver stops, the video's compositor is let go, and the end of the link goes to the thread the pod works on ([post]), where the session ends its link and then the
 * transport has no one to call, each of those two also on its own. No Android in it: the steps are handed in, so the order and the containment are tested on the JVM.
 */
@Suppress("LongParameterList") // one function per step of the release, so that each is tested on its own
internal class PodRelease(
    private val closeDesk: () -> Unit,
    private val stopAndroidAuto: () -> Unit,
    private val releaseVideo: () -> Unit,
    /** On the pod's thread: the session stops and its last line is written. */
    private val endLink: () -> Unit,
    /** On the pod's thread, after [endLink]: the transport's listener and observer are let go. */
    private val clearTransport: () -> Unit,
    /** Runs a block on the pod's thread. */
    private val post: (() -> Unit) -> Unit,
    private val report: (String, Throwable) -> Unit,
) {
    /** Lets everything go; returns how many steps threw (the later ones ran all the same). */
    fun run(): Int = ReleaseSteps.runAll(
        listOf(
            "pairing desk" to closeDesk,
            "Android Auto" to stopAndroidAuto,
            "video" to releaseVideo,
            "pod link" to { post { ReleaseSteps.runAll(listOf("end of the link" to endLink, "transport" to clearTransport), report) } },
        ),
        report,
    )
}
