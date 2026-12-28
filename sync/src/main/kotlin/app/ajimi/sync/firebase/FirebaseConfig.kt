package app.ajimi.sync.firebase

import java.io.IOException

/**
 * Le projet Firebase du carnet. Ni l'un ni l'autre n'est un secret, mais ils viennent de l'invitation : on les
 * contrôle avant de s'en servir dans une adresse.
 */
data class FirebaseConfig(val projectId: String, val apiKey: String) {
    init {
        require(PROJECT.matches(projectId)) { "Identifiant de projet Firebase invalide" }
        require(API_KEY.matches(apiKey)) { "Clé d'API Firebase invalide" }
    }

    private companion object {
        val PROJECT = Regex("^[a-z][a-z0-9-]{4,28}[a-z0-9]$")
        val API_KEY = Regex("^[A-Za-z0-9_-]{20,100}$")
    }
}

/** Un petit texte gardé sur le téléphone, dans le stockage privé de l'app. */
interface TextStore {
    suspend fun load(): String?
    suspend fun save(value: String)
}

/** Firebase a répondu, mais pas ce qu'on attendait. Les messages ne contiennent ni jeton ni contenu. */
sealed class FirebaseException(message: String) : IOException(message)

/** Le quota gratuit est atteint (il repart chaque jour), ou trop de demandes d'un coup. Rien n'est perdu : on reprendra. */
class QuotaReachedException : FirebaseException("Quota Firebase atteint")

/** Ce téléphone n'est pas, ou n'est plus, un appareil du carnet. */
class AccessRefusedException : FirebaseException("Ce téléphone n'a pas accès au carnet")

/** Le compte anonyme de ce téléphone n'existe plus : il faut une nouvelle invitation. */
class AccountLostException : FirebaseException("Compte Firebase de ce téléphone introuvable")

/** Google refuse la clé d'API ou la création de comptes anonymes : le projet est mal réglé, ou mal recopié. */
class SetupRefusedException : FirebaseException("Projet Firebase mal réglé")

/** L'instantané du carnet dépasse ce que l'app accepte de décompresser (AJI-119). Réessayer n'y changerait rien. */
class SnapshotTooLargeException : FirebaseException("Instantané trop gros")

class FirebaseUnavailableException(detail: String) : FirebaseException("Firebase indisponible : $detail")
