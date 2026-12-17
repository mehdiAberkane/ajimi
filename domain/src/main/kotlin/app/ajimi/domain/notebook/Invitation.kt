package app.ajimi.domain.notebook

import app.ajimi.domain.journal.UuidV7

/**
 * L'invitation à rejoindre un carnet, sous forme de lien `ajimi://join?notebook=<id>…`.
 *
 * Affichée en QR code, elle s'ouvre depuis l'appareil photo de l'autre téléphone et lance Ajimi
 * directement sur l'écran « Rejoindre » ; elle peut aussi être collée à la main.
 *
 * Par le dossier partagé, elle ne contient que l'identifiant du carnet. Par Firebase ([firebase]), elle donne accès
 * au carnet : à ne montrer qu'à la personne invitée.
 */
data class Invitation(val notebookId: String, val firebase: FirebaseInvitation? = null) {
    init {
        require(UuidV7.isValid(notebookId)) { "Identifiant de carnet invalide" }
    }

    fun link(): String = PREFIX + notebookId + firebase?.let { f ->
        "&member=${f.memberId}&code=${f.code}&key=${f.key}&project=${f.projectId}&api=${f.apiKey}" + if (f.newMember) "&new=1" else ""
    }.orEmpty()

    /** Jamais le contenu : il donne accès au carnet. */
    override fun toString(): String = "Invitation(${if (firebase == null) "dossier" else "Firebase"})"

    companion object {
        private const val PREFIX = "ajimi://join?notebook="
        const val MAX_LENGTH = 600
        private val FIREBASE = setOf("member", "code", "key", "project", "api")

        /** [text] : le lien complet, ou l'identifiant du carnet seul. `null` si ce n'est pas une invitation. */
        fun parse(text: String): Invitation? {
            val trimmed = text.trim()
            if (trimmed.length > MAX_LENGTH) return null
            val parts = trimmed.removePrefix(PREFIX).split('&')
            val notebookId = parts.first().lowercase().takeIf(UuidV7::isValid) ?: return null
            if (parts.size == 1) return Invitation(notebookId)
            if (!trimmed.startsWith(PREFIX)) return null
            val values = parts.drop(1).associate { it.substringBefore('=') to it.substringAfter('=', "") }
            if (values.size != parts.size - 1 || values.keys - "new" != FIREBASE || values["new"] !in setOf(null, "1")) return null
            val firebase = FirebaseInvitation(
                memberId = values.getValue("member"),
                code = values.getValue("code"),
                key = values.getValue("key"),
                projectId = values.getValue("project"),
                apiKey = values.getValue("api"),
                newMember = "new" in values,
            )
            return Invitation(notebookId, firebase.takeIf { it.isValid() } ?: return null)
        }
    }
}

/**
 * @param memberId le membre que ce téléphone représentera, et lui seul.
 * @param code à usage unique, valable un jour au plus.
 * @param key la clé de chiffrement du carnet.
 * @param newMember une personne qui n'est pas encore dans le carnet : elle choisira son nom en arrivant.
 */
data class FirebaseInvitation(
    val memberId: String,
    val code: String,
    val key: String,
    val projectId: String,
    val apiKey: String,
    val newMember: Boolean,
) {
    internal fun isValid() = UuidV7.isValid(memberId) && CODE.matches(code) && KEY.matches(key) &&
        PROJECT.matches(projectId) && API_KEY.matches(apiKey)

    override fun toString(): String = "FirebaseInvitation(secrète)"

    private companion object {
        val CODE = Regex("^[A-Za-z0-9_-]{22,64}$")
        val KEY = Regex("^[A-Za-z0-9_-]{43}$")
        val PROJECT = Regex("^[a-z][a-z0-9-]{4,28}[a-z0-9]$")
        val API_KEY = Regex("^[A-Za-z0-9_-]{20,100}$")
    }
}

object MemberName {
    const val MAX_LENGTH = 40

    /** Le nom nettoyé (espaces en trop retirés), ou `null` s'il est vide ou trop long. */
    fun clean(raw: String): String? {
        val name = raw.trim().replace(Regex("\\s+"), " ")
        return name.takeIf { it.isNotEmpty() && it.length <= MAX_LENGTH && it.none(Char::isISOControl) }
    }
}
