package app.ajimi.data.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** Où reprendre un transport quitté : son [cursor] de lecture, et [mark], le rang des entrées qu'il a déjà reçues. */
@Serializable
data class ResumePoint(val cursor: String?, val mark: Long)

/**
 * Les points de reprise des transports quittés (AJI-93), par clé : « firebase », ou « folder: » suivi du dossier.
 * Revenir à un transport ne relit et ne renvoie que ce qui a changé depuis qu'on l'a quitté.
 */
object ResumePoints {
    const val FIREBASE = "firebase"

    fun folder(uri: String) = "folder:$uri"

    private val serializer = MapSerializer(String.serializer(), ResumePoint.serializer())
    private val json = Json { ignoreUnknownKeys = true }

    /** Une valeur illisible vaut « rien de noté » : on repart de zéro, comme avant. */
    fun decode(value: String?): Map<String, ResumePoint> =
        value?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()

    fun encode(points: Map<String, ResumePoint>): String? = points.takeIf { it.isNotEmpty() }?.let { json.encodeToString(serializer, it) }
}
