package com.reau.app.bikes

import android.content.SharedPreferences
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs

/** How many writings still reach the disk: the same one in several stores is a phone that ends after so many, whichever store they are to. */
internal class Writes(var left: Int = Int.MAX_VALUE)

/**
 * A store whose writings stop reaching the disk after [left] of them. As Android's, a writing that fails is in memory all the same, and the next one that goes takes it along; [restart] is the app ended: what the disk
 * has is what there is.
 */
internal class FailingPrefs(private val real: FakePrefs = FakePrefs(), left: Int = Int.MAX_VALUE, writes: Writes = Writes(left)) : SharedPreferences by real {
    var left: Int by writes::left
    val map get() = real.map
    private val disk = LinkedHashMap<String, Any?>()

    fun restart() {
        real.map.clear()
        real.map.putAll(disk)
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
                editor.commit()
                if (left <= 0) return false
                left--
                disk.clear()
                disk.putAll(real.map)
                return true
            }
        }
    }
}
