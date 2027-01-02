package com.reau.app.bikes

import android.content.SharedPreferences
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs

/** How many writings still reach the disk: the same one in several stores is a phone that ends after so many, whichever store they are to. */
internal class Writes(var left: Int = Int.MAX_VALUE)

/**
 * A store whose writings stop reaching the disk after [left] of them, or, this store alone, after [own]. As Android's, a writing that fails is in memory all the same, and the next one that goes takes it along; [restart] is
 * the app ended: what the disk has is what there is, and it takes writings again.
 */
internal class FailingPrefs(private val real: FakePrefs = FakePrefs(), left: Int = Int.MAX_VALUE, writes: Writes = Writes(left)) : SharedPreferences by real {
    var left: Int by writes::left
    var own = Int.MAX_VALUE
    val map get() = real.map

    /** Is told of each writing, before it. */
    var onWrite: () -> Unit = {}
    private val disk = LinkedHashMap<String, Any?>()

    /** What the disk has under [key]. */
    fun disk(key: String): Any? = disk[key]

    fun restart() {
        real.map.clear()
        real.map.putAll(disk)
        own = Int.MAX_VALUE
    }

    /** The app ended when this had [then], in the memory and on the disk. */
    fun restart(then: Map<String, Any?>) {
        disk.clear()
        disk.putAll(then)
        restart()
    }

    override fun edit(): SharedPreferences.Editor {
        val editor = real.edit()
        return object : SharedPreferences.Editor by editor {
            private val self get() = this

            override fun putString(key: String, value: String?) = self.also { editor.putString(key, value) }
            override fun putInt(key: String, value: Int) = self.also { editor.putInt(key, value) }
            override fun putBoolean(key: String, value: Boolean) = self.also { editor.putBoolean(key, value) }
            override fun remove(key: String) = self.also { editor.remove(key) }

            override fun apply() {
                commit()
            }

            override fun commit(): Boolean {
                onWrite()
                editor.commit()
                if (left <= 0 || own <= 0) return false
                left--
                own--
                disk.clear()
                disk.putAll(real.map)
                return true
            }
        }
    }
}
