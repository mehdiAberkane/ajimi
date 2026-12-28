package app.ajimi.data.photo

import app.ajimi.sync.Sha256
import java.io.File

/**
 * Les photos gardées dans l'app, une par fichier nommé par son SHA-256 : `<sha256>.webp`.
 * Elles sont dans le stockage privé de l'app, exclu des sauvegardes.
 */
class LocalPhotoFiles(private val dir: File) {

    companion object {
        private const val EXTENSION = ".webp"

        fun of(context: android.content.Context) = LocalPhotoFiles(File(context.filesDir, "photos"))
    }

    fun file(sha256: String): File {
        require(Sha256.isValid(sha256)) { "Empreinte invalide" }
        return File(dir, sha256 + EXTENSION)
    }

    /** Un fichier vide est le reste d'une écriture coupée (AJI-128) : la photo est à recevoir de nouveau. */
    fun exists(sha256: String): Boolean = Sha256.isValid(sha256) && file(sha256).length() > 0

    fun read(sha256: String): ByteArray? = file(sha256).takeIf { it.isFile }?.readBytes()

    /** Les empreintes de toutes les photos présentes. */
    fun all(): List<String> = dir.list().orEmpty().filter {
        it.endsWith(EXTENSION)
    }.map { it.removeSuffix(EXTENSION) }.filter(Sha256::isValid)

    /** Efface la photo si son contenu ne correspond plus à son nom : la synchro la redemandera. À n'appeler que si elle ne s'ouvre pas. */
    fun discardIfDamaged(sha256: String) {
        val bytes = read(sha256) ?: return
        if (Sha256.of(bytes) != sha256) delete(sha256)
    }

    /** @return vrai si le fichier était là et ne l'est plus. */
    fun delete(sha256: String): Boolean = file(sha256).delete()

    /** Écrit les octets s'ils correspondent bien à l'empreinte (fichier temporaire puis renommage). */
    fun write(sha256: String, bytes: ByteArray) {
        Sha256.requireMatches(sha256, bytes)
        val target = file(sha256)
        if (exists(sha256)) return
        dir.mkdirs()
        val temp = File(dir, ".$sha256.tmp")
        temp.outputStream().use {
            it.write(bytes)
            // Sur le disque avant le renommage : une coupure de courant laisserait sinon un fichier vide sous son nom final.
            it.fd.sync()
        }
        if (!temp.renameTo(target)) {
            temp.delete()
            check(exists(sha256)) { "Impossible d'enregistrer la photo" }
        }
    }
}
