package app.ajimi.domain.meta

import kotlinx.coroutines.flow.Flow

/** Réglages techniques propres à ce téléphone, jamais synchronisés. */
enum class MetaKey(val storageKey: String) {
    NOTEBOOK_ID("notebook_id"),
    MEMBER_ID("member_id"),

    /** Dossier de synchro choisi dans le sélecteur d'Android (URI SAF). */
    SYNC_FOLDER("sync_folder"),

    /** Curseur opaque du transport de synchro. */
    SYNC_CURSOR("sync_cursor"),

    /** Date (ms) de la dernière synchro réussie. */
    SYNC_LAST_SUCCESS("sync_last_success"),
}

/** Accès aux réglages de [MetaKey], implémenté par la couche données. */
interface AppMetaRepository {
    fun observe(key: MetaKey): Flow<String?>

    /** Enregistre la valeur ; `null` efface la clé. */
    suspend fun set(key: MetaKey, value: String?)
}
