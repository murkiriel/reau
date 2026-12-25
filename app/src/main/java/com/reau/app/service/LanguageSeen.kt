package com.reau.app.service

/** The language of the configuration as last seen: a rotation, the theme or the font size change the configuration and not this. */
internal class LanguageSeen {
    private var tags: String? = null

    /** Whether [now] (the tags of the configuration's locales) is another than the last seen, which it then becomes. The first one seen is no change. */
    fun changed(now: String): Boolean {
        val before = tags
        tags = now
        return before != null && before != now
    }
}
