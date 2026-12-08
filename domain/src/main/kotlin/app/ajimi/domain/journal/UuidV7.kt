package app.ajimi.domain.journal

import java.security.SecureRandom

/**
 * UUID version 7 (RFC 9562) : 48 bits d'horodatage en millisecondes puis 74 bits aléatoires.
 * Générés sur le téléphone, uniques sans coordination, et triés à peu près par date de création.
 */
object UuidV7 {
    private val random = SecureRandom()
    private val FORMAT = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

    fun generate(nowMillis: Long = System.currentTimeMillis()): String {
        val bytes = ByteArray(16).also(random::nextBytes)
        for (i in 0 until 6) bytes[i] = (nowMillis ushr (8 * (5 - i))).toByte()
        bytes[6] = ((bytes[6].toInt() and 0x0f) or 0x70).toByte()
        bytes[8] = ((bytes[8].toInt() and 0x3f) or 0x80).toByte()
        val hex = bytes.joinToString("") { "%02x".format(it) }
        return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-" +
            "${hex.substring(16, 20)}-${hex.substring(20)}"
    }

    fun isValid(value: String): Boolean = FORMAT.matches(value)
}
