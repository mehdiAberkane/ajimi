package app.ajimi.ui.backup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.ajimi.sync.crypto.PassphraseFile

/** Une nouvelle phrase, tapée deux fois. */
interface PassphraseForm {
    var passphrase: String
    var repeated: String
    val passphraseReady: Boolean get() = PassphraseFile.isLongEnough(passphrase) &&
        PassphraseFile.normalize(passphrase) == PassphraseFile.normalize(repeated)

    fun forgetPassphrase() {
        passphrase = ""
        repeated = ""
    }
}

/** En mémoire seulement : ni dans l'état sauvegardé de l'écran, ni sur le disque. */
class PassphraseInMemory : PassphraseForm {
    override var passphrase by mutableStateOf("")
    override var repeated by mutableStateOf("")
}
