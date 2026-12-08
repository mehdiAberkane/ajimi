package app.ajimi.data.takeout

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.ajimi.domain.takeout.GoogleSavedLists
import app.ajimi.domain.takeout.SavedList
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.inject.Inject

/** Ce qu'on a pu lire des fichiers choisis. */
data class TakeoutRead(val lists: List<SavedList>, val unreadable: Int)

/**
 * Lit les listes enregistrées de Google Maps dans les fichiers choisis par l'utilisateur :
 * l'archive Takeout (.zip) telle quelle, ou les fichiers CSV qu'elle contient.
 * Les fichiers sont seulement lus, jamais copiés, et chaque lecture est bornée.
 */
class TakeoutFiles @Inject constructor(@param:ApplicationContext private val context: Context) {

    suspend fun read(uris: List<Uri>): TakeoutRead = withContext(Dispatchers.IO) {
        val lists = mutableListOf<SavedList>()
        var unreadable = 0
        for (uri in uris.take(MAX_FILES)) {
            val name = displayName(uri)
            val found = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    if (name.endsWith(".zip", ignoreCase = true)) readZip(input) else listOfNotNull(readCsv(name, input))
                }
            }.getOrNull()
            if (found.isNullOrEmpty()) unreadable++ else lists += found
        }
        TakeoutRead(lists.sortedByDescending { it.places.size }, unreadable)
    }

    private fun readCsv(name: String, input: InputStream): SavedList? {
        val bytes = input.readAtMost(GoogleSavedLists.MAX_CHARS.toLong()) ?: return null
        return GoogleSavedLists.parse(name, bytes.toString(Charsets.UTF_8))
    }

    /** Les CSV de l'archive ; le reste (photos, JSON…) est sauté sans être décompressé. */
    private fun readZip(input: InputStream): List<SavedList> {
        val lists = mutableListOf<SavedList>()
        var entries = 0
        var total = 0L
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (++entries > MAX_ZIP_ENTRIES) break
                if (entry.isDirectory || !entry.name.endsWith(".csv", ignoreCase = true)) continue
                val bytes = zip.readAtMost(GoogleSavedLists.MAX_CHARS.toLong()) ?: continue
                total += bytes.size
                if (total > MAX_ZIP_CSV_BYTES) break
                GoogleSavedLists.parse(entry.name, bytes.toString(Charsets.UTF_8))?.let(lists::add)
            }
        }
        return lists
    }

    private fun displayName(uri: Uri): String =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment.orEmpty()

    companion object {
        const val MAX_FILES = 50
        const val MAX_ZIP_ENTRIES = 5_000
        const val MAX_ZIP_CSV_BYTES = 20L * 1024 * 1024

        /** Au plus [limit] octets ; @return `null` si le flux en contient davantage. */
        internal fun InputStream.readAtMost(limit: Long): ByteArray? {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var read = 0L
            while (true) {
                val n = read(buffer)
                if (n < 0) break
                read += n
                if (read > limit) return null
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        }
    }
}
