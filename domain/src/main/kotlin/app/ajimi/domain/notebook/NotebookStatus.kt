package app.ajimi.domain.notebook

/**
 * État du carnet sur ce téléphone.
 *
 * Le carnet est créé ou rejoint au premier lancement (AJI-3) ; d'ici là, il n'est pas configuré.
 */
sealed interface NotebookStatus {
    data object NotConfigured : NotebookStatus

    /**
     * @param notebookId identifiant du carnet partagé par les deux membres.
     * @param memberId identifiant de la personne qui tient ce téléphone (pas de l'appareil).
     */
    data class Configured(val notebookId: String, val memberId: String) : NotebookStatus
}
