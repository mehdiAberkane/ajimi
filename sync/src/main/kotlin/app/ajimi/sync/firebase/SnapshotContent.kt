package app.ajimi.sync.firebase

import app.ajimi.sync.SyncEnvelope
import app.ajimi.sync.crypto.NewerCipherFormatException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Ce qu'un instantané peut contenir une fois décompressé (AJI-119). Bien au-delà d'un vrai carnet : quelques Mo compressés
 * peuvent en donner des milliers. Vérifié aussi à l'écriture : un instantané publié peut toujours être lu.
 * @param entryBytes une seule entrée, gardée entière en mémoire.
 */
internal class SnapshotLimits(val bytes: Long = 400L * 1024 * 1024, val entries: Int = 1_000_000, val entryBytes: Int = 8 * 1024 * 1024)

/**
 * Le contenu d'un instantané : `{"format":1,"entries":[…]}` compressé, écrit et lu une entrée à la fois. Ni le texte entier
 * ni toutes les entrées ne tiennent en mémoire ensemble.
 */
internal object SnapshotContent {
    const val FORMAT = 1

    @Serializable
    data class Entry(val id: String, val authorId: String, val hlc: String, val schemaVersion: Int, val body: String)

    val json = Json { ignoreUnknownKeys = true }

    /** @return `null` si [entries] dépasse [limits]. */
    fun encode(entries: List<SyncEnvelope>, limits: SnapshotLimits = SnapshotLimits()): ByteArray? {
        if (entries.size > limits.entries) return null
        val out = ByteArrayOutputStream()
        var total = 0L
        GZIPOutputStream(out).use { zip ->
            fun write(text: String): Int {
                val bytes = text.encodeToByteArray()
                zip.write(bytes)
                total += bytes.size
                return bytes.size
            }
            write("""{"format":$FORMAT,"entries":[""")
            entries.forEachIndexed { n, it ->
                if (n > 0) write(",")
                val size = write(json.encodeToString(Entry.serializer(), Entry(it.id, it.authorId, it.hlc, it.schemaVersion, it.body)))
                if (size > limits.entryBytes || total > limits.bytes - TAIL.length) return null
            }
            write(TAIL)
        }
        return out.toByteArray()
    }

    private const val TAIL = "]}"
}

/**
 * Lit un instantané entrée par entrée.
 * @param plain le contenu compressé, déjà déchiffré.
 * @throws NewerCipherFormatException s'il vient d'une version plus récente de l'app.
 * @throws SnapshotTooLargeException s'il dépasse [limits]. @throws FirebaseUnavailableException s'il est illisible.
 */
internal class SnapshotReader(
    val id: String,
    private val notebookId: String,
    plain: ByteArray,
    private val limits: SnapshotLimits = SnapshotLimits(),
) {
    /** Combien d'entrées ont été rendues ou passées. */
    var count = 0
        private set

    private val buffer = ByteArray(BUFFER_BYTES)
    private var at = 0
    private var end = 0
    private var total = 0L
    private var finished = false
    private val input = try {
        GZIPInputStream(ByteArrayInputStream(plain), BUFFER_BYTES)
    } catch (_: IOException) {
        throw unreadable()
    }

    init {
        // Le format d'abord : le reste d'un format plus récent peut avoir une forme que cette version ne sait pas lire.
        val start = StringBuilder()
        do {
            start.append(byte().toInt().toChar())
        } while (start.last() != '[' && start.length < MAX_START &&
            !(start.length > 1 && start.last() == '{')
        )
        val format = START.find(start)?.groupValues?.get(1)?.toIntOrNull()
        if (format != null && format > SnapshotContent.FORMAT) throw NewerCipherFormatException()
        if (format == null || start.last() != '[') throw unreadable()
    }

    /** L'entrée suivante, ou `null` à la fin. */
    fun next(): SyncEnvelope? {
        val text = element(keep = true) ?: return null
        val entry = try {
            SnapshotContent.json.decodeFromString(SnapshotContent.Entry.serializer(), text.toString(Charsets.UTF_8.name()))
        } catch (_: SerializationException) {
            throw unreadable()
        }
        return SyncEnvelope(entry.id, notebookId, entry.authorId, entry.hlc, entry.schemaVersion, entry.body)
    }

    /** Jusqu'à [max] entrées ; moins que [max] à la fin. */
    fun take(max: Int): List<SyncEnvelope> {
        val page = mutableListOf<SyncEnvelope>()
        while (page.size < max) page += next() ?: break
        return page
    }

    /** Passe [n] entrées déjà rendues à une lecture précédente. */
    fun skip(n: Int) {
        repeat(n) { if (element(keep = false) == null) return }
    }

    /**
     * Le prochain objet de la liste, repéré par ses accolades hors des textes. En UTF-8, un octet de `{`, `}`, `"` ou `\\`
     * ne fait jamais partie d'un autre caractère.
     * @param keep faux pour seulement passer dessus : le résultat est alors vide.
     */
    private fun element(keep: Boolean): ByteArrayOutputStream? {
        if (finished) return null
        var b = byte()
        while (b != OPEN) {
            if (b == END) {
                finished = true
                return null
            }
            if (b != COMMA) throw unreadable()
            b = byte()
        }
        if (++count > limits.entries) throw SnapshotTooLargeException()
        val out = ByteArrayOutputStream()
        var size = 0
        var depth = 0
        var quoted = false
        var escaped = false
        while (true) {
            if (++size > limits.entryBytes) throw SnapshotTooLargeException()
            if (keep) out.write(b.toInt())
            when {
                escaped -> escaped = false
                quoted -> if (b == ESCAPE) {
                    escaped = true
                } else if (b == QUOTE) {
                    quoted = false
                }
                b == QUOTE -> quoted = true
                b == OPEN -> depth++
                b == CLOSE -> if (--depth == 0) return out
            }
            b = byte()
        }
    }

    private fun byte(): Byte {
        if (at == end) {
            at = 0
            end = try {
                input.read(buffer)
            } catch (_: IOException) {
                throw unreadable()
            }
            if (end <= 0) throw unreadable()
            total += end
            if (total > limits.bytes) throw SnapshotTooLargeException()
        }
        return buffer[at++]
    }

    private fun unreadable() = FirebaseUnavailableException("instantané illisible")

    private companion object {
        const val BUFFER_BYTES = 64 * 1024
        const val MAX_START = 64
        val START = Regex("""^\{"format":(\d{1,9}),""")
        const val OPEN = '{'.code.toByte()
        const val CLOSE = '}'.code.toByte()
        const val END = ']'.code.toByte()
        const val COMMA = ','.code.toByte()
        const val QUOTE = '"'.code.toByte()
        const val ESCAPE = '\\'.code.toByte()
    }
}
