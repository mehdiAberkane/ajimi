package app.ajimi.server

import app.ajimi.domain.journal.Hlc
import app.ajimi.domain.journal.UuidV7
import app.ajimi.sync.SyncEnvelope
import app.ajimi.sync.server.ServerApi

object Ids {
    fun isNotebook(id: String) = UuidV7.isValid(id)
    fun isMember(id: String) = UuidV7.isValid(id)

    /**
     * Ce que le serveur exige d'une entrée envoyée par [member] : son carnet, en son nom, de forme sage.
     * Le contenu ([SyncEnvelope.body]) n'est pas lu, seulement borné : chaque téléphone le vérifie à la lecture.
     */
    fun check(envelope: SyncEnvelope, member: Member): String? = when {
        envelope.notebookId != member.notebookId -> "Entrée d'un autre carnet"
        envelope.authorId != member.memberId -> "Entrée au nom d'un autre membre"
        !UuidV7.isValid(envelope.id) -> "Identifiant d'entrée invalide"
        Hlc.parse(envelope.hlc) == null -> "Horloge invalide"
        envelope.schemaVersion !in 1..1_000 -> "Version de schéma invalide"
        envelope.body.length > ServerApi.MAX_BODY_CHARS -> "Entrée trop grande"
        else -> null
    }
}
