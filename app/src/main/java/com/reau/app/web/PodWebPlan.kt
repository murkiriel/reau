package com.reau.app.web

import com.reau.app.video.PodVideo

/**
 * The plan of the picture the network server serves in the pod's mode, held apart from the plan the screens find ([com.reau.app.video.PodVideoNow]): the server's encoder is made for one shape, so the shape
 * of what the browsers see, the page's size, the strokes' pixels and the conversion of the browser's finger all follow THIS plan, which changes in two ways only: the real size of the frame that arrives
 * ([seen], which changes what is cut from the picture and never its shape) and [adopt], which the server calls between bringing itself down and up again ([WebBridge.restart]), for the plan B. Between the
 * plan B's decision and that step the server goes on as it was (a page with the old video is not told another size, and a stroke is not converted with another rectangle).
 */
internal class PodWebPlan(first: PodVideo) {
    @Volatile var plan: PodVideo = first
        private set

    /** The picture the browsers see: the announced usable rectangle of [plan], fitted. */
    val picture: WebPicture get() = plan.touchContent.let { WebPicture.forPod(it.w, it.h) }

    /** The decoder says the real size of the frame ([width]x[height]): the rectangle that is cut follows it, the shape does not. */
    fun seen(width: Int, height: Int) {
        plan = plan.withSeen(width, height)
    }

    /** The plan [video] is the one served from now on: only for the step in which the server is down. */
    fun adopt(video: PodVideo) {
        plan = video
    }
}
