package com.reau.app.bikes

import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * The print of a motorcycle's key, slow to work out on purpose: the names of the dashes and the serials of the Pods are few enough to be tried one by one, and a copy of the trips goes where the rider takes it. Never to
 * be asked on the main thread or the one that receives the dash's packets.
 */
internal object BikePrints {
    private const val ROUNDS = 120_000
    private const val BITS = 128
    private const val SALT_BYTES = 16

    fun salt(): String = ByteArray(SALT_BYTES).also(SecureRandom()::nextBytes).hex()

    fun of(key: String, salt: String): String {
        val spec = PBEKeySpec(key.toCharArray(), salt.toByteArray(), ROUNDS, BITS)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded.hex()
    }

    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }
}
