package standin.content

import android.content.pm.PackageManager

/** The app's context, as far as REau asks it for something: Android's [services], and the words of the screen, which here are the number of each alone. */
open class Context(private val services: Map<String, Any>) {
    open val applicationContext: Context get() = this

    open fun getSystemService(name: String): Any? = services[name]

    /** Only the lines of the ride log ask by the class. */
    fun getSystemService(@Suppress("unused") type: Class<*>): Any? = null

    open fun checkSelfPermission(@Suppress("unused") permission: String): Int = PackageManager.PERMISSION_GRANTED

    fun getString(id: Int): String = "words $id"

    fun getString(id: Int, @Suppress("unused") vararg with: Any?): String = "words $id"
}
