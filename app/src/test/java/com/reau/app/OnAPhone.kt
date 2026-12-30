package com.reau.app

import java.lang.reflect.Method
import org.junit.runners.BlockJUnit4ClassRunner
import org.junit.runners.model.FrameworkMethod
import org.junit.runners.model.Statement

/**
 * Runs each test with an app and an Android of its own, just loaded: what the app keeps for the whole process begins anew, and the classes under `standin` are there in the place of Android's
 * ([PhoneLoader]), which in a unit test answer nothing, with a clock that stands still. The test is loaded with them, so what it names is what the app is given.
 */
internal class OnAPhone(test: Class<*>) : BlockJUnit4ClassRunner(test) {
    override fun methodBlock(method: FrameworkMethod): Statement {
        val anew = PhoneLoader(javaClass.classLoader!!).loadClass(testClass.name)
        return Anew(anew).block(anew.getMethod(method.name))
    }

    private class Anew(test: Class<*>) : BlockJUnit4ClassRunner(test) {
        fun block(method: Method): Statement = methodBlock(FrameworkMethod(method))
    }
}

/**
 * Takes the class `standin.os.SystemClock` for `android.os.SystemClock`, and `com.fake.app.X` for the app's own `com.reau.app.X`, wherever there is one. Each name is as long as the one it stands for, so
 * that it is changed in the class file by changing its letters.
 */
private class PhoneLoader(parent: ClassLoader) : ClassLoader(parent) {
    @Synchronized
    override fun loadClass(name: String, resolve: Boolean): Class<*> =
        findLoadedClass(name) ?: if (OWN.any(name::startsWith)) load(name) else super.loadClass(name, resolve)

    private fun load(name: String): Class<*> {
        val path = name.replace('.', '/') + ".class"
        val standin = STANDINS.entries.fold(path) { it, (standin, real) -> it.replace(real, standin) }
        val file = getResourceAsStream(standin) ?: getResourceAsStream(path) ?: throw ClassNotFoundException(name)
        val text = file.use { it.readBytes() }.toString(Charsets.ISO_8859_1)
        val bytes = STANDINS.entries.fold(text) { it, (standin, real) -> it.replace(standin, real) }.toByteArray(Charsets.ISO_8859_1)
        return defineClass(name, bytes, 0, bytes.size, javaClass.protectionDomain)
    }

    private companion object {
        val STANDINS = mapOf("standin/" to "android/", "com/fake/" to "com/reau/")
        val OWN = listOf("android.", "androidx.", "com.reau.")
    }
}
