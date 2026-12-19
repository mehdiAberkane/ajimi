package app.ajimi.data.sync

import app.ajimi.sync.folder.FileStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Un document d'un [DocumentTree] : fichier ou dossier, connu par son identifiant chez le fournisseur. */
data class TreeDocument(val id: String, val name: String, val directory: Boolean, val size: Long = 0)

/**
 * Les opérations d'un fournisseur de documents, une requête chacune. Toute erreur du fournisseur
 * (droit retiré, dossier disparu…) remonte en [IOException].
 */
interface DocumentTree {
    val rootId: String

    /** Tous les enfants d'un dossier, en une seule requête. */
    fun children(dirId: String): List<TreeDocument>

    fun create(parentId: String, name: String, directory: Boolean): TreeDocument

    /** Renomme ; l'identifiant peut changer. */
    fun rename(document: TreeDocument, name: String): TreeDocument

    fun delete(id: String)

    fun open(id: String): InputStream

    fun overwrite(id: String): OutputStream
}

/**
 * Un [FileStore] sur un [DocumentTree] qui lit chaque dossier une seule fois (AJI-90) : chercher un
 * fichier ne parcourt plus tout le dossier. L'index suit ce que ce store écrit et supprime ; ce que
 * l'outil de synchro ajoute pendant ce temps sera vu à la passe suivante, avec un nouveau store.
 */
class IndexedFileStore(private val tree: DocumentTree) : FileStore {

    private val root = TreeDocument(tree.rootId, "", directory = true)

    /** Les enfants de chaque dossier déjà lu, par nom ; à noms égaux, le premier, comme `findFile`. */
    private val index = HashMap<String, LinkedHashMap<String, TreeDocument>>()

    private fun childrenOf(dir: TreeDocument): LinkedHashMap<String, TreeDocument> = index.getOrPut(dir.id) {
        LinkedHashMap<String, TreeDocument>().also { map -> tree.children(dir.id).forEach { map.putIfAbsent(it.name, it) } }
    }

    private fun find(path: List<String>): TreeDocument? = path.fold<String, TreeDocument?>(root) { dir, name ->
        dir?.takeIf { it.directory }?.let { childrenOf(it)[name] }
    }

    private fun mkdirs(path: List<String>): TreeDocument = path.fold(root) { dir, name ->
        val children = childrenOf(dir)
        children[name]?.takeIf { it.directory } ?: tree.create(dir.id, name, directory = true).also { children[name] = it }
    }

    override suspend fun list(dir: List<String>): List<String> = withContext(Dispatchers.IO) {
        if (dir.isNotEmpty()) FileStore.requireSafe(dir)
        val folder = if (dir.isEmpty()) root else find(dir)
        folder?.takeIf { it.directory }?.let { childrenOf(it).keys.toList() }.orEmpty()
    }

    override suspend fun read(path: List<String>, maxBytes: Long): ByteArray? = withContext(Dispatchers.IO) {
        FileStore.requireSafe(path)
        val file = find(path)?.takeIf { !it.directory } ?: return@withContext null
        if (file.size > maxBytes) throw IOException("Fichier trop gros")
        tree.open(file.id).use {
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
    override suspend fun write(path: List<String>, bytes: ByteArray): Unit = withContext(Dispatchers.IO) {
        FileStore.requireSafe(path)
        val dir = mkdirs(path.dropLast(1))
        val children = childrenOf(dir)
        try {
            val name = path.last()
            val tempName = ".$name.tmp"
            children.remove(tempName)?.let { tree.delete(it.id) }
            val temp = tree.create(dir.id, tempName, directory = false)
            children[tempName] = temp
            tree.overwrite(temp.id).use { it.write(bytes) }
            children.remove(name)?.let { tree.delete(it.id) }
            val written = tree.rename(temp, name)
            children.remove(tempName)
            children[name] = written.copy(name = name, size = bytes.size.toLong())
        } catch (e: IOException) {
            // L'index de ce dossier n'est plus sûr : il sera relu.
            index.remove(dir.id)
            throw e
        }
    }

    override suspend fun exists(path: List<String>): Boolean = withContext(Dispatchers.IO) {
        FileStore.requireSafe(path)
        find(path) != null
    }

    override suspend fun delete(path: List<String>): Unit = withContext(Dispatchers.IO) {
        FileStore.requireSafe(path)
        val file = find(path)?.takeIf { !it.directory } ?: return@withContext
        tree.delete(file.id)
        val parent = if (path.size == 1) root else find(path.dropLast(1))
        parent?.let { childrenOf(it).remove(path.last()) }
        Unit
    }
}
