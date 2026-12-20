package app.ajimi.sync.crypto

import app.ajimi.sync.Sha256
import app.ajimi.sync.SyncEnvelope
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Contenu chiffré par une version plus récente d'Ajimi. À ne pas traiter comme un contenu abîmé : le sauter
 * le perdrait pour de bon, alors qu'une mise à jour de l'app suffit à le lire.
 */
class NewerCipherFormatException : IOException("Contenu chiffré par une version plus récente d'Ajimi")

/**
 * Chiffre le journal et les photos d'un carnet avant qu'ils ne quittent le téléphone (AJI-53).
 *
 * Forme d'un contenu chiffré : `version (1 octet) | nonce (12) | AES-256-GCM (contenu, puis sceau de 16)`.
 *
 * Le sceau couvre aussi ce qui reste lisible autour (carnet, entrée, auteur, horloge, version du journal, ou nom de
 * la photo) : le transport ne peut ni modifier un contenu, ni le présenter sous un autre auteur, une autre date ou un
 * autre carnet. Il peut toujours en cacher, et il voit les tailles.
 */
class NotebookCipher(key: NotebookKey, private val notebookId: String) {
    private val entryKey = SecretKeySpec(key.derive("ajimi/v1/journal"), "AES")
    private val photoKey = SecretKeySpec(key.derive("ajimi/v1/photo"), "AES")
    private val photoNameKey = key.derive("ajimi/v1/photo-name")
    private val random = SecureRandom()

    /** Le corps de [envelope], chiffré. */
    fun sealEntry(envelope: SyncEnvelope): ByteArray {
        require(envelope.notebookId == notebookId) { "Entrée d'un autre carnet" }
        return seal(entryKey, envelope.body.encodeToByteArray(), context(envelope))
    }

    /**
     * L'entrée en clair. [header] porte ce que le transport a rendu autour de [sealed] ; son corps est ignoré.
     * @return `null` si le contenu est abîmé, falsifié, ou chiffré avec une autre clé.
     */
    fun openEntry(header: SyncEnvelope, sealed: ByteArray): SyncEnvelope? {
        if (header.notebookId != notebookId) return null
        return open(entryKey, sealed, context(header))?.let { header.copy(body = it.decodeToString()) }
    }

    /** Un instantané du journal (AJI-110), chiffré : [id] le lie à son document, il ne peut pas être échangé. */
    fun sealSnapshot(id: String, plain: ByteArray): ByteArray = seal(entryKey, plain, context("snapshot", notebookId, id))

    /** @return `null` si l'instantané est abîmé, falsifié, ou d'un autre carnet. */
    fun openSnapshot(id: String, sealed: ByteArray): ByteArray? = open(entryKey, sealed, context("snapshot", notebookId, id))

    /**
     * Le nom d'une photo sur le transport. Son empreinte SHA-256 ne convient pas : qui possède déjà l'image
     * pourrait vérifier qu'elle est dans le carnet.
     */
    fun photoName(sha256: String): String {
        require(Sha256.isValid(sha256)) { "Empreinte SHA-256 mal formée" }
        return hmacSha256(photoNameKey, sha256.encodeToByteArray()).joinToString("") { "%02x".format(it) }
    }

    /** @throws IllegalArgumentException si [sha256] ne correspond pas à [bytes]. */
    fun sealPhoto(sha256: String, bytes: ByteArray): ByteArray {
        Sha256.requireMatches(sha256, bytes)
        return seal(photoKey, bytes, context("photo", notebookId, sha256))
    }

    /** @return `null` si le contenu est abîmé, falsifié, chiffré avec une autre clé, ou celui d'une autre photo. */
    fun openPhoto(sha256: String, sealed: ByteArray): ByteArray? =
        open(photoKey, sealed, context("photo", notebookId, sha256))?.takeIf { Sha256.of(it) == sha256 }

    private fun seal(key: SecretKeySpec, plain: ByteArray, context: ByteArray): ByteArray {
        val nonce = ByteArray(NONCE_SIZE).also(random::nextBytes)
        return byteArrayOf(VERSION) + nonce + cipher(Cipher.ENCRYPT_MODE, key, nonce, context).doFinal(plain)
    }

    private fun open(key: SecretKeySpec, sealed: ByteArray, context: ByteArray): ByteArray? {
        if (sealed.size < OVERHEAD || sealed[0] < VERSION) return null
        if (sealed[0] > VERSION) throw NewerCipherFormatException()
        val nonce = sealed.copyOfRange(1, 1 + NONCE_SIZE)
        return try {
            cipher(Cipher.DECRYPT_MODE, key, nonce, context).doFinal(sealed, 1 + NONCE_SIZE, sealed.size - 1 - NONCE_SIZE)
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    private fun cipher(mode: Int, key: SecretKeySpec, nonce: ByteArray, context: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(context)
        }

    private fun context(e: SyncEnvelope) = context("journal", e.notebookId, e.id, e.authorId, e.hlc, e.schemaVersion.toString())

    /** Chaque valeur précédée de sa longueur : deux listes différentes ne donnent jamais les mêmes octets. */
    private fun context(vararg values: String): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            values.forEach {
                val value = it.encodeToByteArray()
                out.writeInt(value.size)
                out.write(value)
            }
        }
        return bytes.toByteArray()
    }

    companion object {
        private const val VERSION: Byte = 1

        /** La version de chiffrement la plus récente que cette app sait lire. */
        const val FORMAT_VERSION: Int = VERSION.toInt()
        private const val NONCE_SIZE = 12
        private const val TAG_BITS = 128

        /** Octets ajoutés au contenu par le chiffrement. */
        const val OVERHEAD = 1 + NONCE_SIZE + TAG_BITS / 8
    }
}

internal fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray =
    Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)
