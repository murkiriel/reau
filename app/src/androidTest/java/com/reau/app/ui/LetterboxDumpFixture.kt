package com.reau.app.ui

/** Lines of `dumpsys input` as a phone (Android 14) wrote them, with the Pod's own activity on the screen: four letterbox windows and two ordinary windows, the lines' numbers in front. */
object LetterboxDumpFixture {
    const val POD = "com.reau.app.pod"

    val phone: String = """
        625: channelName='Letterbox_bottom_ActivityRecord{f1a1d97 u0 com.reau.app.pod/com.reau.app.MainActivity t7401} (server)', status=NORMAL, monitor=false, responsive=true
        613: channelName='Letterbox_right_ActivityRecord{f1a1d97 u0 com.reau.app.pod/com.reau.app.MainActivity t7401} (server)', status=NORMAL, monitor=false, responsive=true
        523: channelName='Letterbox_left_ActivityRecord{f1a1d97 u0 com.reau.app.pod/com.reau.app.MainActivity t7401} (server)', status=NORMAL, monitor=false, responsive=true
        347: channelName='273938e com.reau.app.pod/com.reau.app.MainActivity (server)', status=NORMAL, monitor=false, responsive=true
        600: channelName='Letterbox_top_ActivityRecord{f1a1d97 u0 com.reau.app.pod/com.reau.app.MainActivity t7401} (server)', status=NORMAL, monitor=false, responsive=true
        790: channelName='d9b9c44 com.reau.app.pod/com.reau.app.MainActivity (server)', status=NORMAL, monitor=false, responsive=true
    """.trimIndent()
}
