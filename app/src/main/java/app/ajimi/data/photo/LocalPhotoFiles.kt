package app.ajimi.data.photo

import app.ajimi.sync.Sha256
import java.io.File

/**
 * Les photos gardées dans l'app, une par fichier nommé par son SHA-256 : `<sha256>.webp`.
 * Elles sont dans le stockage privé de l'app, exclu des sauvegardes.
 */
class LocalPhotoFiles(private val dir: File) {

    companion object {
        fun of(context: android.content.Context) = LocalPhotoFiles(File(context.filesDir, "photos"))
    }

    fun file(sha256: String): File {
        require(Sha256.isValid(sha256)) { "Empreinte invalide" }
        return File(dir, "$sha256.webp")
    }

    fun exists(sha256: String): Boolean = Sha256.isValid(sha256) && file(sha256).isFile

    fun read(sha256: String): ByteArray? = file(sha256).takeIf { it.isFile }?.readBytes()

    /** Écrit les octets s'ils correspondent bien à l'empreinte (fichier temporaire puis renommage). */
    fun write(sha256: String, bytes: ByteArray) {
        Sha256.requireMatches(sha256, bytes)
        val target = file(sha256)
        if (target.isFile) return
        dir.mkdirs()
        val temp = File(dir, ".$sha256.tmp")
        temp.writeBytes(bytes)
        if (!temp.renameTo(target)) {
            temp.delete()
            check(target.isFile) { "Impossible d'enregistrer la photo" }
        }
    }
}
