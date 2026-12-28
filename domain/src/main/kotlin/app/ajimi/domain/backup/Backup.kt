package app.ajimi.domain.backup

import app.ajimi.domain.journal.JournalEntry
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * La sauvegarde du carnet : une archive zip qui contient
 * - `manifest.json` : de quel carnet il s'agit ([BackupManifest]) ;
 * - `journal.jsonl` : toutes les entrées du journal, une par ligne. C'est la vraie sauvegarde :
 *   la réimporter rejoue le journal, avec les mêmes contrôles que la synchro, sans doublon ;
 * - `online.json` : de quoi revenir au carnet en ligne, clé comprise. **Seulement dans une sauvegarde chiffrée** (AJI-81) ;
 * - `photos/<sha256>.webp` : les photos, vérifiées par leur empreinte à la restauration ;
 * - `restaurants.csv`, `visites.csv`, `plats.csv` : une copie lisible dans un tableur (jamais relue).
 */
object Backup {
    const val FORMAT = "ajimi-backup"
    const val VERSION = 1

    const val MANIFEST = "manifest.json"
    const val JOURNAL = "journal.jsonl"
    const val ONLINE = "online.json"
    const val PHOTOS_DIR = "photos/"
    const val PHOTO_EXTENSION = ".webp"

    const val MAX_MANIFEST_BYTES = 64L * 1024
    const val MAX_ONLINE_BYTES = 16L * 1024
    const val MAX_JOURNAL_BYTES = 200L * 1024 * 1024
    const val MAX_LINE_CHARS = 128 * 1024
    const val MAX_PHOTO_BYTES = 20L * 1024 * 1024
    const val MAX_ZIP_ENTRIES = 100_000

    /** Toutes les photos d'une restauration : plus de dix mille, à la taille où l'app les garde. */
    const val MAX_ALL_PHOTOS_BYTES = 4L * 1024 * 1024 * 1024

    /** Ce qu'une restauration laisse toujours libre sur le téléphone. */
    const val MIN_FREE_BYTES = 300L * 1024 * 1024

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encodeManifest(manifest: BackupManifest): String = json.encodeToString(BackupManifest.serializer(), manifest)

    /** `null` si ce n'est pas un manifeste de sauvegarde Ajimi qu'on sait lire. */
    fun decodeManifest(text: String): BackupManifest? = runCatching { json.decodeFromString(BackupManifest.serializer(), text) }.getOrNull()
        ?.takeIf { it.format == FORMAT && it.version in 1..VERSION && it.notebookId.isNotBlank() }

    fun encodeEntry(entry: JournalEntry): String = json.encodeToString(JournalEntry.serializer(), entry)

    /** `null` si la ligne est vide, trop longue ou illisible. */
    fun decodeEntry(line: String): JournalEntry? {
        if (line.isBlank() || line.length > MAX_LINE_CHARS) return null
        return runCatching { json.decodeFromString(JournalEntry.serializer(), line) }.getOrNull()
    }

    /** L'empreinte d'une photo d'après son chemin dans l'archive, ou `null` si ce n'est pas une photo. */
    fun photoHash(path: String): String? = path.removePrefix(PHOTOS_DIR).removeSuffix(PHOTO_EXTENSION)
        .takeIf { path.startsWith(PHOTOS_DIR) && path.endsWith(PHOTO_EXTENSION) && it.matches(Regex("^[0-9a-f]{64}$")) }
}

@Serializable
data class BackupManifest(
    val format: String = Backup.FORMAT,
    val version: Int = Backup.VERSION,
    val notebookId: String,
    /** Millisecondes depuis l'époque Unix. */
    val createdAt: Long,
    val entries: Int,
    val photos: Int,
    /** Le membre qui l'a faite : un téléphone vide redevient le sien. Absent des sauvegardes d'avant AJI-81. */
    val memberId: String? = null,
)

/**
 * Un CSV pour les tableurs français : point-virgule, guillemets si besoin, BOM UTF-8.
 * Une cellule qui commence par `=`, `+`, `-`, `@` est préfixée d'une apostrophe pour qu'un tableur
 * ne l'exécute pas comme une formule (injection de formule). Un nombre négatif reste tel quel (AJI-142).
 */
object CsvWriter {
    const val SEPARATOR = ';'
    const val BOM = "\uFEFF"

    private val negativeNumber = Regex("-\\d+([.,]\\d+)?([eE]-?\\d+)?")

    fun cell(value: String): String {
        val safe = if (!negativeNumber.matches(value) && value.firstOrNull() in setOf('=', '+', '-', '@', '\t', '\r')) "'$value" else value
        val needsQuotes = safe.any { it == SEPARATOR || it == '"' || it == '\n' || it == '\r' || it == ',' }
        return if (needsQuotes) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }

    fun row(values: List<String>): String = values.joinToString(SEPARATOR.toString(), transform = ::cell) + "\r\n"

    fun table(header: List<String>, rows: List<List<String>>): String = BOM + row(header) + rows.joinToString("") { row(it) }
}
