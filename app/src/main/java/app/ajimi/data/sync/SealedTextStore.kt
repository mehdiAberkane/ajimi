package app.ajimi.data.sync

import app.ajimi.data.places.SecretBox
import app.ajimi.sync.firebase.TextStore
import java.io.IOException

/**
 * Un texte secret, chiffré par une clé de l'Android Keystore (AJI-121) : une copie du fichier ne se lit pas ailleurs.
 * Un fichier d'avant, en clair, est chiffré à sa première lecture.
 */
class SealedTextStore(private val store: TextStore, private val box: SecretBox) : TextStore {
    /** @return `null` aussi si le texte ne s'ouvre plus ([isLost]). */
    override suspend fun load(): String? {
        val text = store.load()
        if (text.isNullOrEmpty()) return text
        if (text.startsWith(SEALED)) return box.open(text.removePrefix(SEALED))
        // Un Keystore en panne ne coupe pas du carnet un téléphone déjà relié : on réessaiera à la prochaine lecture.
        sealed(text)?.let { store.save(it) }
        return text
    }

    /** @throws IOException si le Keystore ne marche pas : jamais en clair à la place. */
    override suspend fun save(value: String) =
        store.save(if (value.isEmpty()) value else sealed(value) ?: throw IOException("Keystore indisponible"))

    /** Quelque chose est gardé, mais la clé du téléphone qui l'ouvrait n'est plus là. */
    suspend fun isLost(): Boolean = !store.load().isNullOrEmpty() && load() == null

    /** Rouvert avant d'être gardé : la clé du carnet ne se recrée pas. */
    private fun sealed(text: String): String? = runCatching { box.seal(text).takeIf { box.open(it) == text } }.getOrNull()?.let {
        SEALED +
            it
    }

    private companion object {
        /** Ni une clé de carnet ni un compte ne commencent ainsi. */
        const val SEALED = "keystore1:"
    }
}
