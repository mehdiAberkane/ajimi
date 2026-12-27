package app.ajimi.sync.crypto

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Le fichier ne s'ouvre pas avec cette phrase, ou n'est plus celui qui a été écrit.
 * @param atStart dès le premier bloc : c'est le plus souvent la phrase. Plus loin, la phrase est bonne et le fichier abîmé.
 */
class SealedFileException(val atStart: Boolean) : IOException("Fichier chiffré illisible")

/**
 * Un fichier chiffré par une phrase de passe (AJI-54).
 *
 * ```
 * "AJIMI" | version (1 octet) | tours (4) | sel (16) | sel du fichier (16, version 2) | bloc | bloc | …
 * ```
 *
 * - **Clé** : PBKDF2-HMAC-SHA256, lent exprès pour freiner qui essaierait des phrases. Le sel est tiré à chaque fichier :
 *   une clé ne sert donc qu'une fois.
 * - **Version 2** (AJI-156), pour écrire sans redemander la phrase : le résultat de PBKDF2 est gardé ([StandingKey]), et
 *   chaque fichier a sa propre clé, HMAC-SHA256 de ce résultat et d'un sel tiré pour lui. Les nonces ne portant que le
 *   rang du bloc, deux fichiers sous la même clé se trahiraient l'un l'autre.
 * - **Blocs** : 64 Kio en AES-256-GCM, pour ne jamais tenir le fichier en mémoire ni rendre un octet non vérifié. Le
 *   nonce porte le rang du bloc et dit si c'est le dernier : un fichier coupé, rallongé ou réordonné est refusé.
 */
class PassphraseFile private constructor(private val header: ByteArray, private val key: SecretKeySpec) {

    /** Ce qui est écrit dans le flux rendu arrive chiffré dans [output]. Le fermer écrit le dernier bloc. */
    fun seal(output: OutputStream): OutputStream {
        output.write(header)
        return Sealing(output)
    }

    /** Le contenu en clair de [input], placé après l'en-tête. La lecture lève [SealedFileException] si rien ne va plus. */
    fun open(input: InputStream): InputStream = Opening(input)

    private fun cipher(mode: Int, index: Int, last: Boolean): Cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
        val nonce = ByteBuffer.allocate(NONCE_SIZE).putInt(NONCE_SIZE - 5, index).put(NONCE_SIZE - 1, if (last) 1 else 0).array()
        init(mode, key, GCMParameterSpec(TAG_SIZE * 8, nonce))
        updateAAD(header)
    }

    private inner class Sealing(private val output: OutputStream) : OutputStream() {
        private val block = ByteArray(BLOCK_SIZE)
        private var size = 0
        private var index = 0
        private var closed = false

        override fun write(b: Int) = write(byteArrayOf(b.toByte()))

        override fun write(b: ByteArray, off: Int, len: Int) {
            var from = off
            while (from < off + len) {
                // Un bloc plein n'est écrit que s'il y a une suite : sinon, c'est le dernier.
                if (size == BLOCK_SIZE) flushBlock(last = false)
                val count = minOf(BLOCK_SIZE - size, off + len - from)
                b.copyInto(block, size, from, from + count)
                size += count
                from += count
            }
        }

        private fun flushBlock(last: Boolean) {
            output.write(cipher(Cipher.ENCRYPT_MODE, index, last).doFinal(block, 0, size))
            index = Math.incrementExact(index)
            size = 0
        }

        override fun flush() = output.flush()

        override fun close() {
            if (closed) return
            closed = true
            output.use { flushBlock(last = true) }
        }
    }

    private inner class Opening(private val input: InputStream) : InputStream() {
        private var sealed = input.readUpTo(BLOCK_SIZE + TAG_SIZE)
        private var plain = ByteArray(0)
        private var position = 0
        private var index = 0
        private var ended = false

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (position == plain.size) {
                if (ended) return -1
                nextBlock()
            }
            val count = minOf(len, plain.size - position)
            plain.copyInto(b, off, position, position + count)
            position += count
            return count
        }

        private fun nextBlock() {
            val next = input.readUpTo(BLOCK_SIZE + TAG_SIZE)
            val last = next.isEmpty()
            plain = try {
                cipher(Cipher.DECRYPT_MODE, index, last).doFinal(sealed)
            } catch (_: GeneralSecurityException) {
                throw SealedFileException(atStart = index == 0)
            }
            position = 0
            sealed = next
            index = Math.incrementExact(index)
            ended = last
        }

        override fun close() = input.close()
    }

    /** L'en-tête lu d'un fichier chiffré : il dit comment retrouver la clé à partir de la phrase. */
    class Header internal constructor(private val bytes: ByteArray) {
        /** Lent (de l'ordre de la seconde). */
        fun unlock(passphrase: String): PassphraseFile {
            val secret = stretch(bytes, passphrase)
            return PassphraseFile(bytes, if (bytes[MAGIC.size] == VERSION) secret else fileKey(secret, bytes))
        }
    }

    /**
     * De quoi chiffrer d'autres fichiers sans la phrase, qui les ouvrira. La phrase ne s'en déduit pas, mais qui lit cette
     * clé ouvre tous les fichiers écrits avec elle : à garder dans le coffre du téléphone.
     */
    class StandingKey internal constructor(private val prefix: ByteArray, private val secret: SecretKeySpec) {
        /** De quoi écrire un nouveau fichier. Rapide. */
        fun newFile(): PassphraseFile {
            val header = prefix + ByteArray(SALT_SIZE).also(SecureRandom()::nextBytes)
            return PassphraseFile(header, fileKey(secret, header))
        }

        fun encode(): String = Base64.getEncoder().encodeToString(prefix + secret.encoded)

        companion object {
            /** @return `null` si [text] n'est pas une clé écrite par [encode]. */
            fun decode(text: String): StandingKey? {
                val bytes = runCatching { Base64.getDecoder().decode(text) }.getOrNull() ?: return null
                if (bytes.size != HEADER_SIZE + SECRET_SIZE || !bytes.copyOf(MAGIC.size).contentEquals(MAGIC)) return null
                if (bytes[MAGIC.size] != VERSION_STANDING) return null
                return StandingKey(bytes.copyOf(HEADER_SIZE), SecretKeySpec(bytes, HEADER_SIZE, SECRET_SIZE, "AES"))
            }
        }
    }

    companion object {
        /** En dessous, une phrase se devine trop vite. */
        const val MIN_LENGTH = 12

        /** Recommandation OWASP pour PBKDF2-HMAC-SHA256. */
        private const val ITERATIONS = 600_000

        /** Bornes à la lecture : un fichier piégé ne doit pas occuper le téléphone des heures. */
        private val ACCEPTED_ITERATIONS = 100_000..5_000_000

        private val MAGIC = "AJIMI".encodeToByteArray()
        private const val VERSION: Byte = 1
        private const val VERSION_STANDING: Byte = 2
        private const val SECRET_SIZE = 32
        private const val SALT_SIZE = 16
        private val HEADER_SIZE = MAGIC.size + 1 + Int.SIZE_BYTES + SALT_SIZE
        private const val NONCE_SIZE = 12
        private const val TAG_SIZE = 16
        internal const val BLOCK_SIZE = 64 * 1024

        /** La même phrase, quels que soient le clavier (accents composés ou non) et les espaces en trop. */
        fun normalize(passphrase: String): String =
            Normalizer.normalize(passphrase, Normalizer.Form.NFKC).trim().replace(Regex("\\s+"), " ")

        fun isLongEnough(passphrase: String): Boolean = normalize(passphrase).let { it.codePointCount(0, it.length) } >= MIN_LENGTH

        /** De quoi écrire un nouveau fichier. Lent (de l'ordre de la seconde). */
        fun create(passphrase: String): PassphraseFile = create(passphrase, ITERATIONS)

        internal fun create(passphrase: String, iterations: Int): PassphraseFile {
            val header = newHeader(VERSION, passphrase, iterations)
            return PassphraseFile(header, stretch(header, passphrase))
        }

        /** Voir [StandingKey]. Lent (de l'ordre de la seconde). */
        fun standing(passphrase: String): StandingKey = standing(passphrase, ITERATIONS)

        internal fun standing(passphrase: String, iterations: Int): StandingKey {
            val prefix = newHeader(VERSION_STANDING, passphrase, iterations)
            return StandingKey(prefix, stretch(prefix, passphrase))
        }

        private fun newHeader(version: Byte, passphrase: String, iterations: Int): ByteArray {
            require(isLongEnough(passphrase)) { "Phrase de passe trop courte" }
            val header = ByteArrayOutputStream()
            DataOutputStream(header).use {
                it.write(MAGIC)
                it.writeByte(version.toInt())
                it.writeInt(iterations)
                it.write(ByteArray(SALT_SIZE).also(SecureRandom()::nextBytes))
            }
            return header.toByteArray()
        }

        /**
         * Lit l'en-tête de [input]. @return `null` si ce n'est pas un fichier chiffré par une phrase.
         * @throws NewerCipherFormatException s'il vient d'une version plus récente de l'app.
         */
        fun readHeader(input: InputStream): Header? {
            val bytes = input.readUpTo(HEADER_SIZE)
            if (bytes.size < HEADER_SIZE || !bytes.copyOf(MAGIC.size).contentEquals(MAGIC)) return null
            val version = bytes[MAGIC.size]
            if (version > VERSION_STANDING) throw NewerCipherFormatException()
            if (version < VERSION || iterations(bytes) !in ACCEPTED_ITERATIONS) return null
            if (version == VERSION) return Header(bytes)
            val fileSalt = input.readUpTo(SALT_SIZE)
            return if (fileSalt.size == SALT_SIZE) Header(bytes + fileSalt) else null
        }

        private fun iterations(header: ByteArray) = ByteBuffer.wrap(header).getInt(MAGIC.size + 1)

        /** La clé d'un seul fichier : [header] finit par le sel tiré pour lui. */
        private fun fileKey(secret: SecretKeySpec, header: ByteArray): SecretKeySpec {
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secret.encoded, "HmacSHA256")) }
            return SecretKeySpec(mac.doFinal(header), "AES")
        }

        private fun stretch(header: ByteArray, passphrase: String): SecretKeySpec {
            val salt = header.copyOfRange(HEADER_SIZE - SALT_SIZE, HEADER_SIZE)
            val spec = PBEKeySpec(normalize(passphrase).toCharArray(), salt, iterations(header), 256)
            try {
                val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
                return SecretKeySpec(key, "AES")
            } finally {
                spec.clearPassword()
            }
        }

        /** [limit] octets, ou moins si le flux s'arrête avant. */
        private fun InputStream.readUpTo(limit: Int): ByteArray {
            val bytes = ByteArray(limit)
            var size = 0
            while (size < limit) {
                val count = read(bytes, size, limit - size)
                if (count < 0) break
                size += count
            }
            return bytes.copyOf(size)
        }
    }
}
