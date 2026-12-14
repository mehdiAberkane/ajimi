package app.ajimi.server

import app.ajimi.sync.Sha256
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Les photos, rangées par carnet et nommées par leur SHA-256 : `photos/<carnet>/<sha256>.webp`.
 * Écrites d'abord dans un fichier temporaire, puis déplacées : une photo n'est jamais à moitié écrite.
 */
class PhotoStore(private val root: Path) {

    /** @throws IllegalArgumentException si l'empreinte ne correspond pas. */
    fun put(notebookId: String, sha256: String, bytes: ByteArray) {
        Sha256.requireMatches(sha256, bytes)
        val target = path(notebookId, sha256)
        if (Files.exists(target)) return
        Files.createDirectories(target.parent)
        val tmp = Files.createTempFile(target.parent, ".upload-", ".tmp")
        try {
            Files.write(tmp, bytes)
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(tmp)
        }
    }

    fun get(notebookId: String, sha256: String): ByteArray? {
        if (!Sha256.isValid(sha256)) return null
        val file = path(notebookId, sha256)
        return if (Files.isRegularFile(file)) Files.readAllBytes(file) else null
    }

    /** Les empreintes des photos du carnet. */
    fun list(notebookId: String): List<String> {
        require(Ids.isNotebook(notebookId)) { "Carnet invalide" }
        return root.resolve(notebookId).toFile().list().orEmpty()
            .filter { it.endsWith(EXTENSION) }
            .map { it.removeSuffix(EXTENSION) }
            .filter(Sha256::isValid)
            .sorted()
    }

    /** Sans effet si la photo n'y est pas. @throws IllegalArgumentException si l'empreinte est mal formée. */
    fun delete(notebookId: String, sha256: String) {
        Files.deleteIfExists(path(notebookId, sha256))
    }

    /** Le carnet et l'empreinte sont vérifiés avant : aucun « .. » ni séparateur ne peut s'y glisser. */
    private fun path(notebookId: String, sha256: String): Path {
        require(Ids.isNotebook(notebookId)) { "Carnet invalide" }
        require(Sha256.isValid(sha256)) { "Empreinte SHA-256 mal formée" }
        return root.resolve(notebookId).resolve(sha256 + EXTENSION)
    }

    private companion object {
        const val EXTENSION = ".webp"
    }
}
