package app.ajimi.domain.meta

import kotlinx.coroutines.flow.Flow

/** Réglages techniques propres à ce téléphone, jamais synchronisés. */
enum class MetaKey(val storageKey: String) {
    NOTEBOOK_ID("notebook_id"),
    MEMBER_ID("member_id"),

    /** Dossier de synchro choisi dans le sélecteur d'Android (URI SAF). */
    SYNC_FOLDER("sync_folder"),

    /** Le transport de la synchro : « firebase », ou absent pour le dossier partagé. */
    SYNC_TRANSPORT("sync_transport"),

    /** Curseur opaque du transport de synchro. */
    SYNC_CURSOR("sync_cursor"),

    /** Date (ms) de la dernière synchro réussie. */
    SYNC_LAST_SUCCESS("sync_last_success"),

    /** La place prise en ligne par les photos, en octets, à la dernière synchro. Absent avec le dossier. */
    SYNC_ONLINE_BYTES("sync_online_bytes"),

    /** Où reprendre chaque transport quitté (AJI-93) : son curseur et ce qu'il a déjà reçu. Voir ResumePoints. */
    SYNC_RESUME("sync_resume"),

    /** Les champs perdus par une version trop ancienne ont été rattrapés, une fois pour toutes (AJI-112). */
    JOURNAL_REPAIRED("journal_repaired"),

    /** La version de l'app qui a rejoué les entrées gardées pour plus tard (AJI-115) : inutile de recommencer avant la suivante. */
    DEFERRED_REPLAYED_BY("deferred_replayed_by"),

    /** Jusqu'à quelle date les entrées datées dans le futur ont été rejouées. */
    DEFERRED_REPLAYED_UNTIL("deferred_replayed_until"),

    /** Dernier rangement du journal local (AJI-110) : les entrées remplacées depuis, déjà envoyées, sont oubliées. */
    JOURNAL_TIDIED("journal_tidied"),

    /** Dernière fois que le propriétaire a regardé s'il pouvait compacter le journal en ligne (AJI-110). */
    SYNC_COMPACTION_CHECK("sync_compaction_check"),

    /** Les entrées reçues et refusées par le téléphone du propriétaire, une par ligne (AJI-113). */
    SYNC_REFUSED("sync_refused"),
}

/** Accès aux réglages de [MetaKey], implémenté par la couche données. */
interface AppMetaRepository {
    fun observe(key: MetaKey): Flow<String?>

    /** Enregistre la valeur ; `null` efface la clé. */
    suspend fun set(key: MetaKey, value: String?)
}
