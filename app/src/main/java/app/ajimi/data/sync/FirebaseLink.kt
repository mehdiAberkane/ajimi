package app.ajimi.data.sync

import android.content.Context
import app.ajimi.domain.notebook.NotebookStatus
import app.ajimi.sync.crypto.NotebookCipher
import app.ajimi.sync.crypto.NotebookKey
import app.ajimi.sync.firebase.AccountLostException
import app.ajimi.sync.firebase.FirebaseAccount
import app.ajimi.sync.firebase.FirebaseConfig
import app.ajimi.sync.firebase.FirebaseHttp
import app.ajimi.sync.firebase.FirebaseNotebook
import app.ajimi.sync.firebase.FirebaseSyncBackend
import app.ajimi.sync.firebase.TextStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.inject.Inject
import javax.inject.Singleton

/** Le carnet en ligne n'a pas pu être créé : pas autorisé dans la console, ou déjà créé par un autre téléphone. */
class NotebookNotAllowedException : IOException("Carnet refusé par Firebase")

/**
 * Ce qui relie ce téléphone à Firebase (AJI-72) : le projet, le compte anonyme et la clé du carnet.
 *
 * Gardés dans le stockage privé de l'app, hors de toute sauvegarde, comme le carnet lui-même. Ils restent là après un
 * retour au dossier : le compte et la clé ne se recréent pas.
 */
@Singleton
class FirebaseLink @Inject constructor(@ApplicationContext context: Context, private val http: FirebaseHttp) {
    @Serializable
    private data class SavedConfig(val projectId: String, val apiKey: String)

    private val dir = File(context.noBackupFilesDir, "firebase")
    private val savedConfig = store("config")
    private var account: Pair<FirebaseConfig, FirebaseAccount>? = null

    /**
     * Crée le carnet en ligne depuis ce téléphone. Peut être refait sans risque après une coupure.
     * @throws IllegalArgumentException si [projectId] ou [apiKey] n'ont pas la bonne forme.
     * @throws NotebookNotAllowedException si Firebase refuse ce carnet.
     */
    suspend fun found(projectId: String, apiKey: String, notebook: NotebookStatus.Configured) {
        val config = FirebaseConfig(projectId.trim(), apiKey.trim())
        val account = account(config).also { it.create() }
        // La clé d'abord : un carnet en ligne dont la clé se serait perdue ne servirait à rien.
        if (key(notebook.notebookId) == null) keyStore(notebook.notebookId).save(NotebookKey.generate().encode())
        if (!FirebaseNotebook(config, notebook.notebookId, account, http).found(notebook.memberId)) throw NotebookNotAllowedException()
        savedConfig.save(Json.encodeToString(SavedConfig.serializer(), SavedConfig(config.projectId, config.apiKey)))
    }

    /** @param knownPhotos les empreintes de toutes les photos que le carnet connaît, retirées comprises. */
    suspend fun transport(notebook: NotebookStatus.Configured, knownPhotos: suspend () -> Collection<String>): SyncTransport {
        val config = config() ?: throw AccountLostException()
        val key = key(notebook.notebookId) ?: throw AccountLostException()
        val account = account(config)
        val cipher = NotebookCipher(key, notebook.notebookId)
        return SyncTransport(
            backend = FirebaseSyncBackend(
                config,
                notebook.notebookId,
                cipher,
                account,
                store("photos-${config.projectId}-${notebook.notebookId}"),
                knownPhotos,
                http,
            ),
            ownEntriesOnly = true,
            members = FirebaseNotebook(config, notebook.notebookId, account, http)::members,
        )
    }

    private suspend fun config(): FirebaseConfig? = savedConfig.load()?.let { text ->
        runCatching { Json.decodeFromString(SavedConfig.serializer(), text).let { FirebaseConfig(it.projectId, it.apiKey) } }.getOrNull()
    }

    /** Le même objet d'une synchro à l'autre : son jeton sert une heure. */
    private fun account(config: FirebaseConfig): FirebaseAccount = account?.takeIf { it.first == config }?.second
        ?: FirebaseAccount(config, store("account-${config.projectId}"), http).also { account = config to it }

    private suspend fun key(notebookId: String): NotebookKey? = keyStore(notebookId).load()?.let(NotebookKey::parse)

    private fun keyStore(notebookId: String) = store("key-$notebookId")

    private fun store(name: String): TextStore = FileTextStore(File(dir, name))
}

/** Un texte dans un fichier, remplacé d'un coup : une coupure laisse l'ancien ou le nouveau, jamais un morceau. */
class FileTextStore(private val file: File) : TextStore {
    override suspend fun load(): String? = withContext(Dispatchers.IO) { file.takeIf { it.isFile }?.readText() }

    override suspend fun save(value: String) {
        withContext(Dispatchers.IO) {
            val dir = file.parentFile!!.also { it.mkdirs() }
            val temp = File(dir, ".${file.name}.tmp")
            temp.outputStream().use {
                it.write(value.encodeToByteArray())
                it.fd.sync()
            }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
