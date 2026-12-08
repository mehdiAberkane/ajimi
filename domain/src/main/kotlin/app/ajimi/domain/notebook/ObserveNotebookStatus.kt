package app.ajimi.domain.notebook

import app.ajimi.domain.meta.AppMetaRepository
import app.ajimi.domain.meta.MetaKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** Suit l'état du carnet : configuré seulement si le carnet et le membre sont connus. */
class ObserveNotebookStatus(private val meta: AppMetaRepository) {
    operator fun invoke(): Flow<NotebookStatus> =
        combine(meta.observe(MetaKey.NOTEBOOK_ID), meta.observe(MetaKey.MEMBER_ID)) { notebook, member ->
            if (notebook.isNullOrBlank() || member.isNullOrBlank()) {
                NotebookStatus.NotConfigured
            } else {
                NotebookStatus.Configured(notebookId = notebook, memberId = member)
            }
        }.distinctUntilChanged()
}
