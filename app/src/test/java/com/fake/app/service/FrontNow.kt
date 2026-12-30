package com.fake.app.service

import com.reau.app.service.FrontWatch

/** Whether REau is in front, as the test says ([watch]): the real one knows it by REau's screen, which is not there in a unit test. */
internal object FrontNow {
    val watch = FrontWatch { true }
    val resumed: Boolean get() = watch.resumed
    val resumes: Int get() = watch.resumes
    val frontMs: Long get() = watch.frontMs

    fun cameBack(since: Int): Boolean = watch.cameBack(since)
}
