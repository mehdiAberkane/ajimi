package app.ajimi.data.sync

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Le dossier partagé choisi par l'utilisateur dans le sélecteur d'Android (Storage Access Framework) :
 * Ajimi n'a accès qu'à ce dossier, sans permission de stockage. Un store par passe de synchro.
 */
fun safFileStore(context: Context, treeUri: Uri): IndexedFileStore = IndexedFileStore(SafDocumentTree(context.contentResolver, treeUri))

/**
 * Les requêtes au fournisseur, sans `DocumentFile` : son `findFile` demande le nom de chaque enfant
 * un par un (AJI-90).
 */
private class SafDocumentTree(private val resolver: ContentResolver, private val treeUri: Uri) : DocumentTree {

    override val rootId: String = provider { DocumentsContract.getTreeDocumentId(treeUri) }

    private fun uri(id: String) = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)

    override fun children(dirId: String): List<TreeDocument> = provider {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirId)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
        val cursor = resolver.query(children, columns, null, null, null) ?: throw IOException("Dossier illisible")
        cursor.use {
            buildList {
                while (it.moveToNext()) {
                    val id = it.getString(0) ?: continue
                    val name = it.getString(1) ?: continue
                    val size = if (it.isNull(3)) 0 else it.getLong(3)
                    add(TreeDocument(id, name, directory = it.getString(2) == Document.MIME_TYPE_DIR, size = size))
                }
            }
        }
    }

    override fun create(parentId: String, name: String, directory: Boolean): TreeDocument = provider {
        val mime = if (directory) Document.MIME_TYPE_DIR else MIME
        val created = DocumentsContract.createDocument(resolver, uri(parentId), mime, name) ?: throw IOException("Création impossible")
        TreeDocument(DocumentsContract.getDocumentId(created), name, directory)
    }

    override fun rename(document: TreeDocument, name: String): TreeDocument = provider {
        val renamed = DocumentsContract.renameDocument(resolver, uri(document.id), name) ?: throw IOException("Renommage impossible")
        document.copy(id = DocumentsContract.getDocumentId(renamed), name = name)
    }

    override fun delete(id: String) = provider {
        if (!DocumentsContract.deleteDocument(resolver, uri(id))) throw IOException("Suppression impossible")
    }

    override fun open(id: String): InputStream = provider { resolver.openInputStream(uri(id)) ?: throw IOException("Lecture impossible") }

    override fun overwrite(id: String): OutputStream = provider {
        resolver.openOutputStream(uri(id), "wt") ?: throw IOException("Écriture impossible")
    }

    /** Droit retiré, dossier disparu, fournisseur arrêté : tout devient une [IOException], que la synchro sait traiter. */
    private inline fun <T> provider(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw e
    } catch (e: RuntimeException) {
        throw IOException("Dossier partagé inaccessible", e)
    }

    private companion object {
        /** Un type neutre : sinon certains fournisseurs ajoutent leur propre extension au nom. */
        const val MIME = "application/octet-stream"
    }
}
