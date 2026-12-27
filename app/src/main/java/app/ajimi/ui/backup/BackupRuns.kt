package app.ajimi.ui.backup

import android.net.Uri
import app.ajimi.data.backup.BackupExporter
import app.ajimi.data.backup.BackupImporter
import app.ajimi.data.backup.BackupRestore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * L'export ou la restauration en cours, gardé hors de l'écran (AJI-132) : quitter l'écran ne coupe rien, et y revenir
 * montre où on en est. Pas une tâche de fond d'Android : la phrase de passe devrait alors être écrite sur le disque.
 */
@Singleton
class BackupRuns(private val exporter: BackupExporter, private val importer: BackupImporter, dispatcher: CoroutineDispatcher) {
    @Inject constructor(exporter: BackupExporter, importer: BackupImporter) : this(exporter, importer, Dispatchers.Default)

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val mutable = MutableStateFlow<BackupState>(BackupState.Idle)
    val state: StateFlow<BackupState> = mutable.asStateFlow()

    val busy get() = mutable.value is BackupState.Exporting || mutable.value is BackupState.Restoring

    /** Restauration lancée depuis l'accueil : c'est un dialogue par-dessus le carnet, pas l'écran Sauvegarde, qui en dit la suite. */
    @Volatile
    var fromWelcome = false

    fun export(target: Uri, passphrase: String?) {
        if (busy) return
        mutable.value = BackupState.Exporting
        scope.launch {
            mutable.value = runCatching { exporter.export(target, passphrase) }
                .fold({ BackupState.Exported(it) }, { BackupState.Failed })
        }
    }

    /** La phrase est perdue : le fichier que le sélecteur vient de créer, vide, est retiré. */
    fun passphraseForgotten(target: Uri) {
        mutable.value = BackupState.PassphraseForgotten
        scope.launch { exporter.discardIfEmpty(target) }
    }

    fun restore(source: Uri, passphrase: String?, confirmed: Boolean) {
        if (busy) return
        mutable.value = BackupState.Restoring(0)
        scope.launch {
            mutable.value = runCatching { importer.restore(source, passphrase, confirmed) { mutable.value = BackupState.Restoring(it) } }
                .fold(
                    {
                        when (it) {
                            is BackupRestore.NeedsPassphrase -> BackupState.Locked(source, it.wrong)
                            is BackupRestore.NeedsConfirmation -> BackupState.Confirming(source, it.changes)
                            else -> BackupState.Restored(it)
                        }
                    },
                    { BackupState.Failed },
                )
        }
    }

    /** Oublie le dernier résultat, sauf si quelque chose est en cours. */
    fun clear() {
        if (busy) return
        fromWelcome = false
        mutable.value = BackupState.Idle
    }
}
