package app.ajimi.sync

import java.security.MessageDigest

/** Empreinte SHA-256 en hexadécimal minuscule : le nom d'une photo partout (téléphone, dossier, serveur). */
object Sha256 {
    private val HEX = Regex("^[0-9a-f]{64}$")

    fun of(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun isValid(value: String): Boolean = HEX.matches(value)

    /** @throws IllegalArgumentException si [sha256] est mal formé ou ne correspond pas à [bytes]. */
    fun requireMatches(sha256: String, bytes: ByteArray) {
        require(isValid(sha256)) { "Empreinte SHA-256 mal formée" }
        require(of(bytes) == sha256) { "L'empreinte SHA-256 ne correspond pas au contenu" }
    }
}
