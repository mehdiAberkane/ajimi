package app.ajimi.data.sync

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import app.ajimi.sync.folder.FileStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Le dossier partagé choisi par l'utilisateur dans le sélecteur d'Android (Storage Access Framework) :
 * Ajimi n'a accès qu'à ce dossier, sans permission de stockage.
 */
class SafFileStore(private val context: Context, treeUri: Uri) : FileStore {

    private val root = DocumentFile.fromTreeUri(context, treeUri) ?: throw IOException("Dossier inaccessible")

    private fun find(path: List<String>): DocumentFile? = path.fold<String, DocumentFile?>(root) { dir, name -> dir?.findFile(name) }

    private fun mkdirs(path: List<String>): DocumentFile = path.fold(root) { dir, name ->
        dir.findFile(name)?.takeIf { it.isDirectory } ?: dir.createDirectory(name) ?: throw IOException("Dossier impossible")
    }

    override suspend fun list(dir: List<String>): List<String> = withContext(Dispatchers.IO) {
        if (dir.isNotEmpty()) FileStore.requireSafe(dir)
        val folder = if (dir.isEmpty()) root else find(dir)
        folder?.takeIf { it.isDirectory }?.let(::names).orEmpty()
    }

    /** Les noms en une seule requête : [DocumentFile.getName] en ferait une par fichier. */
    private fun names(folder: DocumentFile): List<String> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(folder.uri, DocumentsContract.getDocumentId(folder.uri))
        val cursor = context.contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?: throw IOException("Dossier illisible")
        return cursor.use { buildList { while (it.moveToNext()) it.getString(0)?.let(::add) } }
    }

    override suspend fun read(path: List<String>, maxBytes: Long): ByteArray? = withContext(Dispatchers.IO) {
        FileStore.requireSafe(path)
        val file = find(path)?.takeIf { it.isFile } ?: return@withContext null
        if (file.length() > maxBytes) throw IOException("Fichier trop gros")
        val input = context.contentResolver.openInputStream(file.uri) ?: return@withContext null
        input.use {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = it.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                if (out.size() > maxBytes) throw IOException("Fichier trop gros")
            }
            out.toByteArray()
        }
    }

    /** Écrit d'abord un fichier caché, puis le renomme : l'outil de synchro ne voit jamais un fichier à moitié écrit. */
    override suspend fun write(path: List<String>, bytes: ByteArray) = withContext(Dispatchers.IO) {
        FileStore.requireSafe(path)
        val dir = mkdirs(path.dropLast(1))
        val name = path.last()
        val tempName = ".$name.tmp"
        dir.findFile(tempName)?.delete()
        val temp = dir.createFile(MIME, tempName) ?: throw IOException("Création impossible")
        val output = context.contentResolver.openOutputStream(temp.uri, "wt") ?: throw IOException("Écriture impossible")
        output.use { it.write(bytes) }
        dir.findFile(name)?.delete()
        if (!temp.renameTo(name)) throw IOException("Renommage impossible")
    }

    override suspend fun exists(path: List<String>): Boolean = withContext(Dispatchers.IO) {
        FileStore.requireSafe(path)
        find(path) != null
    }

    override suspend fun delete(path: List<String>) = withContext(Dispatchers.IO) {
        FileStore.requireSafe(path)
        val file = find(path)?.takeIf { it.isFile } ?: return@withContext
        if (!file.delete()) throw IOException("Suppression impossible")
    }

    private companion object {
        /** Un type neutre : sinon certains fournisseurs ajoutent leur propre extension au nom. */
        const val MIME = "application/octet-stream"
    }
}
