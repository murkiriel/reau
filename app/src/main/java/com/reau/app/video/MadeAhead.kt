package com.reau.app.video

/**
 * Something made ahead for one [K] and kept until it is taken for that same one, or let go of: one at the most. [CompositorGl] keeps here the EGL surface
 * of the encoder that is to take the output from one that still runs, so whether EGL refuses it is known while the other is still drawn on. Pure, so the
 * JVM tests cover it; only the compositor's thread uses it.
 */
internal class MadeAhead<K : Any, V : Any>(private val make: (K) -> V, private val letGo: (V) -> Unit) {
    private var kept: Pair<K, V>? = null

    /** Makes the one for [key], once the one that nobody took is let go of. Throws what [make] throws, and then nothing is kept. */
    fun prepare(key: K) {
        drop()
        kept = key to make(key)
    }

    /** The one made for [key], the caller's from here on. Null when there is none for it: one made for another stays kept. */
    fun take(key: K): V? = kept?.takeIf { it.first === key }?.second?.also { kept = null }

    /** Lets go of the one that nobody took, when it was made for [key] (null: whoever it was made for). */
    fun drop(key: K? = null) {
        val left = kept?.takeIf { key == null || it.first === key } ?: return
        kept = null
        letGo(left.second)
    }
}
