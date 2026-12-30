package standin.app

class KeyguardManager(private val locked: () -> Boolean) {
    fun isKeyguardLocked(): Boolean = locked()
}
