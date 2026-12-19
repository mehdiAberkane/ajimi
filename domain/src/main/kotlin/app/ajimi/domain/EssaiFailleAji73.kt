package app.ajimi.domain

import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/** Faille volontaire (zip slip) pour vérifier que GitHub bloque la fusion (AJI-73). Ne jamais fusionner. */
object EssaiFailleAji73 {
    fun extract(input: InputStream, dir: File) {
        ZipInputStream(input).use { zip ->
            generateSequence { zip.nextEntry }.forEach { entry ->
                File(dir, entry.name).outputStream().use { zip.copyTo(it) }
            }
        }
    }
}
