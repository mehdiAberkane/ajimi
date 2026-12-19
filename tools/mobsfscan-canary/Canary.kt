// Témoin de mobsfscan (AJI-76), hors de toute source compilée : des défauts volontaires qu'il doit
// toujours signaler. S'il n'en voit plus aucun (semgrep absent, règles cassées), tools/mobsfscan.sh échoue
// au lieu de laisser passer une analyse vide.
package canary

import android.content.Context
import android.webkit.WebView

object Canary {
    fun debug() = WebView.setWebContentsDebuggingEnabled(true)

    @Suppress("DEPRECATION")
    fun share(context: Context) = context.openFileOutput("canary.txt", Context.MODE_WORLD_READABLE)
}
