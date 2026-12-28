package app.ajimi.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.ajimi.data.places.KeystoreSecretBox
import app.ajimi.data.places.SecretBox
import app.ajimi.data.sync.FileTextStore
import app.ajimi.domain.backup.AutoBackup
import app.ajimi.domain.meta.AppMetaRepository
import app.ajimi.domain.meta.MetaKey
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.domain.notebook.ObserveNotebookStatus
import app.ajimi.sync.crypto.PassphraseFile
import app.ajimi.sync.firebase.TextStore
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

enum class AutoBackupProblem {
    /** Dossier supprimé, droit retiré, plus de place… */
    FOLDER,

    /** La clé gardée ne s'ouvre plus : il faut redonner la phrase. */
    KEY,
}

/**
 * @param folder `null` : la sauvegarde automatique est coupée.
 * @param missingPhotos les photos absentes de la dernière sauvegarde, pas encore reçues par ce téléphone (AJI-124).
 */
data class AutoBackupState(
    val folder: Uri? = null,
    val since: Long = 0,
    val last: Long? = null,
    val problem: AutoBackupProblem? = null,
    val running: Boolean = false,
    val missingPhotos: Int = 0,
) {
    fun isLate(now: Long): Boolean = folder != null && AutoBackup.isLate(last, since, now)
}

/**
 * La sauvegarde chiffrée de chaque semaine (AJI-156), dans un dossier choisi une fois.
 *
 * La phrase de passe n'est jamais enregistrée : seule l'est une clé qui en est tirée ([PassphraseFile.StandingKey]), fermée
 * par le Keystore d'Android et hors des sauvegardes du téléphone. La phrase, elle, ouvre les fichiers sur n'importe quel téléphone.
 *
 * Une sauvegarde est écrite sous un nom provisoire, relue en entier, puis renommée. Les plus anciennes ne partent qu'après.
 */
@Singleton
class AutoBackups internal constructor(
    private val context: Context,
    private val exporter: BackupExporter,
    private val status: ObserveNotebookStatus,
    private val meta: AppMetaRepository,
    private val store: TextStore,
    private val box: SecretBox,
    private val open: (Uri) -> BackupFolder,
) {
    @Inject constructor(
        @ApplicationContext context: Context,
        exporter: BackupExporter,
        status: ObserveNotebookStatus,
        meta: AppMetaRepository,
    ) : this(
        context,
        exporter,
        status,
        meta,
        FileTextStore(File(context.noBackupFilesDir, "auto-backup/key")),
        KeystoreSecretBox("ajimi-auto-backup"),
        { SafBackupFolder(context, it) },
    )

    private val prefs = context.getSharedPreferences("auto_backup", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val mutable = MutableStateFlow(
        AutoBackupState(
            folder = prefs.getString(FOLDER, null)?.toUri(),
            since = prefs.getLong(SINCE, 0),
            last = prefs.getLong(LAST, -1).takeIf { it >= 0 },
            problem = prefs.getString(PROBLEM, null)?.let { name -> AutoBackupProblem.entries.firstOrNull { it.name == name } },
            missingPhotos = prefs.getInt(MISSING, 0),
        ),
    )
    val state: StateFlow<AutoBackupState> = mutable.asStateFlow()

    /** Le dossier de synchro part chez les autres membres, et son droit d'accès est rendu quand on en change. */
    suspend fun isSyncFolder(folder: Uri): Boolean = meta.observe(MetaKey.SYNC_FOLDER).first() == folder.toString()

    /** Garde la clé et le dossier. La première sauvegarde est due tout de suite. */
    suspend fun enable(folder: Uri, passphrase: String, now: Long = System.currentTimeMillis()): Unit = mutex.withLock {
        withContext(Dispatchers.Default) {
            val sealed = box.seal(PassphraseFile.standing(passphrase).encode())
            context.contentResolver.takePersistableUriPermission(folder, FLAGS)
            store.save(sealed)
        }
        val previous = state.value.folder
        if (previous != null && previous != folder) release(previous)
        prefs.edit {
            putString(FOLDER, folder.toString())
            putLong(SINCE, now)
            remove(LAST)
            remove(MISSING)
            remove(PROBLEM)
        }
        mutable.value = AutoBackupState(folder = folder, since = now)
    }

    /** Oublie la clé et le dossier. Les sauvegardes déjà faites restent. */
    suspend fun disable(): Unit = mutex.withLock {
        store.save("")
        state.value.folder?.let { release(it) }
        prefs.edit { listOf(FOLDER, SINCE, LAST, PROBLEM, MISSING).forEach(::remove) }
        mutable.value = AutoBackupState()
    }

    private suspend fun release(folder: Uri) {
        if (!isSyncFolder(folder)) runCatching { context.contentResolver.releasePersistableUriPermission(folder, FLAGS) }
    }

    /** Fait la sauvegarde si elle est activée et due. */
    suspend fun runIfDue(now: Long = System.currentTimeMillis()): Unit = mutex.withLock {
        val folder = state.value.folder ?: return
        if (!AutoBackup.isDue(state.value.last, now) || status().first() !is NotebookStatus.Configured) return
        mutable.update { it.copy(running = true) }
        try {
            val key = store.load()?.takeIf { it.isNotEmpty() }?.let(box::open)?.let(PassphraseFile.StandingKey::decode)
            var missing = 0
            val problem = if (key == null) {
                AutoBackupProblem.KEY
            } else {
                try {
                    missing = withContext(Dispatchers.IO) { write(open(folder), key.newFile(), now) }.missingPhotos
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    AutoBackupProblem.FOLDER
                }
            }
            prefs.edit {
                if (problem == null) putLong(LAST, now).putInt(MISSING, missing).remove(PROBLEM) else putString(PROBLEM, problem.name)
            }
            mutable.update {
                if (problem ==
                    null
                ) {
                    it.copy(last = now, problem = null, missingPhotos = missing)
                } else {
                    it.copy(problem = problem)
                }
            }
        } finally {
            mutable.update { it.copy(running = false) }
        }
    }

    private suspend fun write(folder: BackupFolder, lock: PassphraseFile, now: Long): BackupExport {
        val name = AutoBackup.fileName(phone(), LocalDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault()))
        val partial = folder.create(name + AutoBackup.PARTIAL)
        val export = try {
            exporter.write(partial, lock, now).also {
                verify(partial, lock)
                folder.rename(partial, name)
            }
        } catch (e: Throwable) {
            runCatching { folder.delete(partial) }
            throw e
        }
        // La nouvelle est bonne : un ménage qui échoue n'en fait pas un échec, il sera refait la prochaine fois.
        runCatching {
            val files = folder.files()
            AutoBackup.toDelete(files.keys.toList(), phone(), name).forEach { old -> runCatching { folder.delete(files.getValue(old)) } }
        }
        return export
    }

    /** Relit tout ce qui vient d'être écrit : chaque bloc est authentifié, le dernier compris. */
    private fun verify(file: Uri, lock: PassphraseFile) {
        val input = context.contentResolver.openInputStream(file)?.buffered() ?: throw IOException("Relecture impossible")
        input.use {
            PassphraseFile.readHeader(it) ?: throw IOException("En-tête illisible")
            val plain = lock.open(it)
            val buffer = ByteArray(64 * 1024)
            while (plain.read(buffer) >= 0) Unit
        }
    }

    /** Le repère de ce téléphone dans les noms de fichiers : tiré au hasard, il ne dit rien de lui. */
    private fun phone(): String = prefs.getString(PHONE, null)
        ?: ByteArray(3).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }.also { prefs.edit { putString(PHONE, it) } }

    class Worker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        @EntryPoint
        @InstallIn(SingletonComponent::class)
        interface Deps {
            fun autoBackups(): AutoBackups
        }

        override suspend fun doWork(): Result {
            // Un échec se retente le lendemain, au passage suivant.
            EntryPointAccessors.fromApplication(applicationContext, Deps::class.java).autoBackups().runIfDue()
            return Result.success()
        }
    }

    companion object {
        private const val FOLDER = "folder"
        private const val SINCE = "since"
        private const val LAST = "last"
        private const val PROBLEM = "problem"
        private const val MISSING = "missingPhotos"
        private const val PHONE = "phone"
        private const val DAILY = "auto-backup"
        private const val NOW = "auto-backup-now"
        private const val FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

        /** Passe une fois par jour, sans réseau : [runIfDue] décide. Après l'activation, une première fois sans attendre. */
        fun schedule(context: Context) {
            val work = WorkManager.getInstance(context)
            work.enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<Worker>().build())
            val calm = Constraints.Builder().setRequiresBatteryNotLow(true).setRequiresStorageNotLow(true).build()
            work.enqueueUniquePeriodicWork(
                DAILY,
                ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<Worker>(1, TimeUnit.DAYS).setConstraints(calm).build(),
            )
        }

        fun cancel(context: Context) {
            val work = WorkManager.getInstance(context)
            work.cancelUniqueWork(NOW)
            work.cancelUniqueWork(DAILY)
        }
    }
}
