package com.reau.app.bikes

import android.content.SharedPreferences
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs

/** A store whose writings stop going after [left] of them, as when the app ends or the disk is full. */
internal class FailingPrefs(private val real: FakePrefs = FakePrefs(), var left: Int = Int.MAX_VALUE) : SharedPreferences by real {
    val map get() = real.map

    override fun edit(): SharedPreferences.Editor {
        val editor = real.edit()
        return object : SharedPreferences.Editor by editor {
            private val self get() = this

            override fun putString(key: String, value: String?) = self.also { editor.putString(key, value) }
            override fun putInt(key: String, value: Int) = self.also { editor.putInt(key, value) }
            override fun putBoolean(key: String, value: Boolean) = self.also { editor.putBoolean(key, value) }
            override fun remove(key: String) = self.also { editor.remove(key) }

            override fun commit(): Boolean {
                if (left <= 0) return false
                left--
                return editor.commit()
            }
        }
    }
}
