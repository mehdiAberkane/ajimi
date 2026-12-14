package app.ajimi.data.photo

import app.ajimi.sync.Sha256
import java.util.concurrent.TimeUnit

/**
 * Efface les photos qui ne servent plus (AJI-45) : retirées d'une visite, ou dont la visite ou le resto est supprimé.
 *
 * Le fichier attend [DELAY_MS] après le moment où CE téléphone a vu que plus rien ne l'utilise. On ne se fie pas à la
 * date de suppression du journal : elle vient de l'horloge d'un autre téléphone. Une photo remise entre-temps est gardée.
 */
class PhotoCleanup(private val files: LocalPhotoFiles, private val index: PhotoIndex) {

    /** Met à jour les attentes, puis efface du téléphone ce qui a assez attendu. @return combien de fichiers. */
    suspend fun cleanPhone(now: Long): Int {
        val used = index.referenced().toSet()
        val unused = (index.removed() + files.all()).filter { Sha256.isValid(it) && it !in used }.toSet()
        val known = index.waiting()
        val waiting = unused.associateWith { known[it] ?: now }
        if (waiting != known) index.saveWaiting(waiting)
        return waiting.filterValues { isOver(it, now) }.keys.count(files::delete)
    }

    /**
     * Ce qu'on peut effacer du transport. Seulement des photos que le journal dit supprimées : une photo inconnue peut
     * être celle d'un autre membre, dont l'entrée n'est pas encore arrivée. À lire après le journal, qui peut en remettre une.
     */
    suspend fun removableFromTransport(now: Long): Set<String> {
        val waiting = index.waiting()
        return index.removed().filter { sha -> waiting[sha]?.let { isOver(it, now) } == true }.toSet()
    }

    private fun isOver(since: Long, now: Long) = now - since >= DELAY_MS

    companion object {
        /** Annoncé dans l'app (photo_remove_body…) : changer les deux ensemble. */
        val DELAY_MS = TimeUnit.DAYS.toMillis(30)
    }
}
