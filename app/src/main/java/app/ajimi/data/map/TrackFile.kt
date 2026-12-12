package app.ajimi.data.map

import android.content.Context
import android.net.Uri
import app.ajimi.data.takeout.TakeoutFiles.Companion.readAtMost
import app.ajimi.domain.map.GpxTrack
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** Lit la trace GPX choisie par l'utilisateur : lecture bornée, rien n'est copié ni envoyé. */
class TrackFile @Inject constructor(@param:ApplicationContext private val context: Context) {

    /** `null` si le fichier est inaccessible, trop gros, ou n'est pas une trace GPX. */
    suspend fun read(uri: Uri): GpxTrack? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readAtMost(GpxTrack.MAX_BYTES.toLong()) }
                ?.let { GpxTrack.parse(it.toString(Charsets.UTF_8)) }
        }.getOrNull()
    }
}
