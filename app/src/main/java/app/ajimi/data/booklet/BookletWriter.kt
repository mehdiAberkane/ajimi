package app.ajimi.data.booklet

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import app.ajimi.data.photo.LocalPhotoFiles
import app.ajimi.data.photo.decode
import app.ajimi.domain.booklet.Booklet
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Écrit un livret dans le fichier choisi par l'utilisateur. Un livret interrompu ne laisse pas un PDF illisible. */
class BookletWriter internal constructor(
    private val context: Context,
    private val files: LocalPhotoFiles,
    private val newPaper: () -> Paper,
) {
    @Inject
    constructor(@ApplicationContext context: Context, files: LocalPhotoFiles) : this(context, files, ::PdfPaper)

    /** @return le livret écrit, avec les seules photos qui y sont. */
    suspend fun write(whole: Booklet, target: Uri, onProgress: (Int) -> Unit): Booklet = withContext(Dispatchers.IO) {
        val booklet = whole.withPhotos(Booklet.MAX_PHOTOS, files::exists)
        val job = coroutineContext
        var unreadable = 0
        val photo = { sha256: String ->
            files.decode(sha256, BookletPdf.PHOTO_PX)?.let(BookletPdf::fit) ?: null.also { unreadable++ }
        }
        try {
            val output = context.contentResolver.openOutputStream(target, "wt") ?: error("Fichier inaccessible")
            output.buffered().use { out ->
                newPaper().use { paper ->
                    BookletPdf(context, paper, photo).write(booklet, out) { index ->
                        job.ensureActive()
                        onProgress(index)
                    }
                }
            }
        } catch (e: Exception) {
            withContext(NonCancellable) { runCatching { DocumentsContract.deleteDocument(context.contentResolver, target) } }
            throw e
        }
        booklet.copy(photosLeftOut = booklet.photosLeftOut + unreadable)
    }
}
