package app.ajimi.ui.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import java.util.WeakHashMap

/** Combien de composants veulent chaque fenêtre protégée : le premier parti ne doit pas découvrir le second. */
private val holders = WeakHashMap<Window, Int>()

/**
 * Tant qu'il est à l'écran : ni capture, ni enregistrement, ni vignette des applis récentes. Un dialogue a sa propre
 * fenêtre, à protéger aussi par `SecureFlagPolicy.SecureOn`.
 */
@Composable
internal fun SecureScreen() {
    val window = LocalContext.current.findActivity()?.window ?: return
    DisposableEffect(window) {
        holders[window] = (holders[window] ?: 0) + 1
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            val left = (holders[window] ?: 1) - 1
            holders[window] = left
            if (left == 0) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
