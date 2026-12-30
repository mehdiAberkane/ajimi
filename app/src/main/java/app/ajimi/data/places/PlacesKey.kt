package app.ajimi.data.places

import android.content.Context
import android.content.pm.PackageManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import app.ajimi.data.journal.NotebookSession
import app.ajimi.data.local.RestaurantDao
import app.ajimi.data.sync.FileTextStore
import app.ajimi.sync.firebase.TextStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/** Chiffre un petit texte avec une clé qui ne sort pas du téléphone. */
interface SecretBox {
    fun seal(plain: String): String

    /** @return `null` si le texte ne s'ouvre pas (clé du téléphone perdue, ou texte abîmé). */
    fun open(sealed: String): String?
}

/** La clé AES vit dans le Keystore d'Android : même une copie du fichier ne se lit pas ailleurs. */
class KeystoreSecretBox(private val alias: String) : SecretBox {
    override fun seal(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val sealed = cipher.iv + cipher.doFinal(plain.encodeToByteArray())
        return Base64.getEncoder().encodeToString(sealed)
    }

    override fun open(sealed: String): String? = runCatching {
        val bytes = Base64.getDecoder().decode(sealed)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, existingKey() ?: return null, GCMParameterSpec(128, bytes, 0, IV_BYTES))
        cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString()
    }.getOrNull()

    private fun keyStore() = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun existingKey(): SecretKey? = keyStore().getKey(alias, null) as? SecretKey

    private fun key(): SecretKey = existingKey() ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
        init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}

/**
 * La clé Google Places de ce téléphone (AJI-104) : chiffrée, hors des sauvegardes (`noBackupFilesDir`),
 * jamais synchronisée ni écrite dans un journal. Elle n'est enregistrée qu'une fois acceptée par Google.
 */
class PlacesKey(private val store: TextStore, private val box: SecretBox, private val places: GooglePlaces) {
    private val mutex = Mutex()
    private val configured = MutableStateFlow<Boolean?>(null)

    /** Une clé est réglée ; `null` tant que ce n'est pas encore lu. */
    val isSet: StateFlow<Boolean?> = configured.asStateFlow()

    /** La clé, ou `null` s'il n'y en a pas (ou si elle ne se déchiffre plus : il faut la ressaisir). */
    suspend fun get(): String? = mutex.withLock {
        store.load()?.takeIf { it.isNotEmpty() }?.let(box::open).also { configured.value = it != null }
    }

    /**
     * Essaie [key] auprès de Google, puis l'enregistre.
     * @throws IllegalArgumentException si elle n'a pas la forme d'une clé Google.
     * @throws PlacesRefusedException si Google la refuse. @throws java.io.IOException si le réseau manque.
     */
    suspend fun set(key: String) {
        val clean = key.trim()
        require(GooglePlaces.looksLikeKey(clean)) { "Pas une clé Google" }
        places.check(clean)
        mutex.withLock {
            store.save(box.seal(clean))
            configured.value = true
        }
    }

    suspend fun clear() = mutex.withLock {
        store.save("")
        configured.value = false
    }
}

@Singleton
class PlacesAccess @Inject constructor(@ApplicationContext context: Context, dao: RestaurantDao, session: NotebookSession) {
    private val dir = File(context.noBackupFilesDir, "places")
    val app: AndroidApp? = androidApp(context)
    val places = GooglePlaces(UrlConnectionPlacesHttp, app)
    val key = PlacesKey(FileTextStore(File(dir, "key")), KeystoreSecretBox("ajimi-places"), places)
    val loader = GooglePlaceLoader(places, key::get)
    val search = PlaceIdSearch(
        dao,
        session,
        places,
        key::get,
        FileTextStore(File(dir, "unresolved")),
        CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    private companion object {
        fun androidApp(context: Context): AndroidApp? = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val cert = info.signingInfo?.apkContentsSigners?.firstOrNull() ?: return null
            // Pas un usage cryptographique : l'empreinte que Google impose. Ne rien ajouter sur la ligne elle-même : CodeQL, où
            // elle est déjà classée (alerte 3), la prendrait pour une nouvelle alerte.
            // nosemgrep: android_kotlin_sha1
            val sha1 = MessageDigest.getInstance("SHA-1").digest(cert.toByteArray())
            AndroidApp(context.packageName, sha1.joinToString("") { "%02X".format(it) })
        }.getOrNull()
    }
}
