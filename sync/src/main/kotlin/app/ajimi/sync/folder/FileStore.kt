package app.ajimi.sync.folder

import java.io.File
import java.io.IOException

/**
 * Un dossier partagé vu comme une arborescence de fichiers. Implémenté par le sélecteur de dossiers
 * d'Android (SAF) dans l'app, et par un simple dossier local dans les tests.
 *
 * Chaque chemin est une liste de segments validés par [FileStore.requireSafe] : jamais de `..`,
 * de `/` ni de nom caché, quel que soit le contenu du dossier.
 */
interface FileStore {
    /** Noms des fichiers et dossiers contenus dans [dir] ; vide s'il n'existe pas. */
    suspend fun list(dir: List<String>): List<String>

    /** Contenu du fichier, ou `null` s'il n'existe pas. @throws IOException s'il dépasse [maxBytes]. */
    suspend fun read(path: List<String>, maxBytes: Long): ByteArray?

    /** Crée ou remplace le fichier, en créant les dossiers manquants. */
    suspend fun write(path: List<String>, bytes: ByteArray)

    suspend fun exists(path: List<String>): Boolean

    /** Supprime le fichier ; sans effet s'il n'existe pas. @throws IOException s'il résiste. */
    suspend fun delete(path: List<String>)

    companion object {
        private val SEGMENT = Regex("^[A-Za-z0-9][A-Za-z0-9._ ()-]{0,199}$")

        fun isSafe(segment: String): Boolean = SEGMENT.matches(segment) && ".." !in segment

        fun requireSafe(path: List<String>) {
            require(path.isNotEmpty() && path.all(::isSafe)) { "Chemin refusé" }
        }
    }
}

/** Un dossier du disque : pour les tests, et pour un futur outil en ligne de commande. */
class DirectoryFileStore(private val root: File) : FileStore {

    private fun resolve(path: List<String>): File {
        FileStore.requireSafe(path)
        return path.fold(root) { dir, name -> File(dir, name) }
    }

    override suspend fun list(dir: List<String>): List<String> = (if (dir.isEmpty()) root else resolve(dir)).list()?.toList().orEmpty()

    override suspend fun read(path: List<String>, maxBytes: Long): ByteArray? {
        val file = resolve(path)
        if (!file.isFile) return null
        if (file.length() > maxBytes) throw IOException("Fichier trop gros")
        return file.readBytes()
    }

    override suspend fun write(path: List<String>, bytes: ByteArray) {
        val file = resolve(path)
        file.parentFile.mkdirs()
        val temp = File(file.parentFile, ".${file.name}.tmp")
        temp.writeBytes(bytes)
        if (!temp.renameTo(file)) {
            file.delete()
            if (!temp.renameTo(file)) throw IOException("Écriture impossible")
        }
    }

    override suspend fun exists(path: List<String>): Boolean = resolve(path).exists()

    override suspend fun delete(path: List<String>) {
        val file = resolve(path)
        if (file.isFile && !file.delete()) throw IOException("Suppression impossible")
    }
}
