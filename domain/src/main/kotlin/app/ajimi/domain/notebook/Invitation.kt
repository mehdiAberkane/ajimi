package app.ajimi.domain.notebook

import app.ajimi.domain.journal.UuidV7

/**
 * L'invitation à rejoindre un carnet : un lien `ajimi://join?notebook=<id>`.
 *
 * Affiché en QR code, il s'ouvre depuis l'appareil photo de l'autre téléphone et lance Ajimi
 * directement sur l'écran « Rejoindre » ; il peut aussi être collé à la main.
 * Il ne contient que l'identifiant du carnet : les données voyagent par la synchro.
 */
object Invitation {
    private const val PREFIX = "ajimi://join?notebook="

    fun link(notebookId: String): String {
        require(UuidV7.isValid(notebookId)) { "Identifiant de carnet invalide" }
        return PREFIX + notebookId
    }

    /** L'identifiant du carnet, que [text] soit le lien complet ou l'identifiant seul ; `null` sinon. */
    fun parse(text: String): String? {
        val trimmed = text.trim()
        val id = if (trimmed.startsWith(PREFIX)) trimmed.removePrefix(PREFIX) else trimmed
        return id.lowercase().takeIf(UuidV7::isValid)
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
