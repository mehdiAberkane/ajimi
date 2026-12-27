package app.ajimi.data.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.IOException

/** Le dossier des sauvegardes automatiques (AJI-156). Tout échec est une [IOException]. */
interface BackupFolder {
    fun files(): Map<String, Uri>
    fun create(name: String): Uri
    fun rename(file: Uri, name: String): Uri
    fun delete(file: Uri)
}

/** Choisi dans le sélecteur d'Android : Ajimi n'a accès qu'à lui, sans permission de stockage. */
class SafBackupFolder(context: Context, private val tree: Uri) : BackupFolder {
    private val resolver = context.contentResolver

    override fun files(): Map<String, Uri> = provider {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val cursor = resolver.query(children, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?: throw IOException("Dossier illisible")
        cursor.use {
            buildMap {
                while (it.moveToNext()) {
                    val id = it.getString(0) ?: continue
                    put(it.getString(1) ?: continue, DocumentsContract.buildDocumentUriUsingTree(tree, id))
                }
            }
        }
    }

    override fun create(name: String): Uri = provider {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        // Un type neutre : sinon certains fournisseurs ajoutent leur propre extension au nom.
        DocumentsContract.createDocument(resolver, parent, "application/octet-stream", name) ?: throw IOException("Création impossible")
    }

    override fun rename(file: Uri, name: String): Uri = provider {
        DocumentsContract.renameDocument(resolver, file, name) ?: throw IOException("Renommage impossible")
    }

    override fun delete(file: Uri) = provider {
        if (!DocumentsContract.deleteDocument(resolver, file)) throw IOException("Suppression impossible")
    }

    /** Droit retiré, dossier disparu, fournisseur arrêté : tout devient une [IOException]. */
    private inline fun <T> provider(block: () -> T): T = try {
        block()
    } catch (e: RuntimeException) {
        throw IOException("Dossier des sauvegardes inaccessible", e)
    }
}
