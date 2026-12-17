package app.ajimi.sync.crypto

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * La clé secrète d'un carnet : 32 octets tirés au hasard, partagés entre ses membres et jamais envoyés au transport.
 * Qui l'a peut lire tout ce que le transport contient ; sans elle, personne ne le peut, pas même l'hébergeur.
 */
class NotebookKey private constructor(private val bytes: ByteArray) {

    /** Sous-clé réservée à un usage (HKDF-Expand, RFC 5869, un seul bloc) : la même clé ne sert jamais à deux choses. */
    internal fun derive(purpose: String): ByteArray = hmacSha256(bytes, purpose.encodeToByteArray() + 1)

    /** Sous forme de texte (base64url, 43 caractères), pour l'invitation. À ne montrer qu'aux membres. */
    fun encode(): String = ENCODER.encodeToString(bytes)

    override fun equals(other: Any?): Boolean = other is NotebookKey && MessageDigest.isEqual(bytes, other.bytes)

    override fun hashCode(): Int = bytes.contentHashCode()

    /** Jamais la clé : un message d'erreur ne doit pas la montrer. */
    override fun toString(): String = "NotebookKey(secrète)"

    companion object {
        private const val SIZE = 32
        private val ENCODER = Base64.getUrlEncoder().withoutPadding()
        private val FORMAT = Regex("^[A-Za-z0-9_-]{43}$")

        fun generate(): NotebookKey = NotebookKey(ByteArray(SIZE).also(SecureRandom()::nextBytes))

        /** La clé écrite par [encode], ou `null` si [text] n'en est pas une. */
        fun parse(text: String): NotebookKey? {
            if (!FORMAT.matches(text)) return null
            return NotebookKey(Base64.getUrlDecoder().decode(text)).takeIf { it.encode() == text }
        }
    }
}
