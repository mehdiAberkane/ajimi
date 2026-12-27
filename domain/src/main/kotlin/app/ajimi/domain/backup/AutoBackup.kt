package app.ajimi.domain.backup

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Quand faire la sauvegarde automatique, et lesquelles garder (AJI-156). */
object AutoBackup {
    const val KEPT = 3
    private const val DAY_MILLIS = 24 * 60 * 60 * 1000L

    /** La tâche passe une fois par jour, jamais à la minute près : un peu moins de sept jours, pour ne pas glisser à huit. */
    private const val EVERY_MILLIS = 7 * DAY_MILLIS - DAY_MILLIS / 2
    private const val LATE_MILLIS = 15 * DAY_MILLIS

    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")

    /** Pas fini d'écrire, ou pas encore relu : jamais pris pour une sauvegarde. */
    const val PARTIAL = ".part"
    private const val EXTENSION = ".ajimi"

    /** @param last la dernière réussie, ou `null`. Une date future (horloge changée) ne bloque rien. */
    fun isDue(last: Long?, now: Long): Boolean = last == null || last > now || now - last >= EVERY_MILLIS

    /** Trop longtemps sans réussite. @param since quand elle a été activée. */
    fun isLate(last: Long?, since: Long, now: Long): Boolean = now - (last ?: since) > LATE_MILLIS

    /** @param phone le repère de ce téléphone : plusieurs peuvent écrire dans le même dossier. */
    fun fileName(phone: String, at: LocalDateTime): String = "ajimi-auto-$phone-${STAMP.format(at)}$EXTENSION"

    /**
     * Ce que ce téléphone peut effacer une fois [written] écrite et relue : ses sauvegardes automatiques au-delà des
     * [KEPT] plus récentes, et ses fichiers restés en plan. Rien d'autre, quel que soit le contenu du dossier.
     */
    fun toDelete(names: List<String>, phone: String, written: String): List<String> {
        val mine = Regex("ajimi-auto-${Regex.escape(phone)}-\\d{4}-\\d{2}-\\d{2}-\\d{6}${Regex.escape(EXTENSION)}")
        val others = names.filter { mine.matches(it) && it != written }.sortedDescending()
        val partial = names.filter { it.endsWith(PARTIAL) && mine.matches(it.removeSuffix(PARTIAL)) }
        return others.drop(KEPT - 1) + partial
    }
}
